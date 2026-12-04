package com.branwilliams.cubes.world;

import com.branwilliams.cubes.builder.MarchingCubesMeshBuilder;
import com.branwilliams.cubes.builder.SectionMeshData;
import com.branwilliams.cubes.builder.SectionMeshUploader;
import com.branwilliams.cubes.lighting.LightingRules;
import com.branwilliams.cubes.lighting.WorldLighting;
import com.branwilliams.cubes.save.StoredColumn;
import com.branwilliams.cubes.save.WorldStore;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.water.WaterMeshData;
import com.branwilliams.cubes.water.WaterMesher;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Loads columns around the camera and unloads them behind it, generating and meshing them on worker threads.
 * <br/><br/>
 * <b>Targets.</b> Each column's target state comes from its Chebyshev distance d (in columns) to the camera's column,
 * with render radius R:
 * <ul>
 *     <li>d ≤ R: {@link ColumnState#READY} (drawn).</li>
 *     <li>d = R + 1: {@link ColumnState#LIT}. Meshing a section reads points from 1 before to 2 past its edges, so
 *     every neighboring column must be final, which means lit.</li>
 *     <li>d = R + 2: {@link ColumnState#GENERATED}. Lighting a column exchanges light with its neighbors, so they need
 *     data.</li>
 *     <li>d ≥ R + 4: unloaded. R + 3 is a gap, so moving back and forth across a ring doesn't load and unload the
 *     same columns over and over.</li>
 * </ul>
 * <b>The ready rule.</b> A column only advances when its neighbors meet the requirement: nothing is lit until its
 * eight neighbors have data, and nothing is meshed while a neighbor is below LIT. That is what keeps seams correct.
 * <br/><br/>
 * <b>Threads.</b> The main thread owns the world and OpenGL. Workers ({@link ChunkJobs}) only touch what is made for
 * them: a column position to generate, or a {@link SectionField} snapshot to polygonize. Results are applied in
 * {@link #update} within a time budget and an upload budget.
 * <br/><br/>
 * <b>Saving.</b> With a {@link WorldStore}, columns are read from the save before they are generated, saved when
 * they unload if they changed (or were newly generated), and saved by {@link #saveAll()} (autosave and quit).
 * <br/><br/>
 * <b>Edits.</b> Sections dirtied by edits are rebuilt in the jobs' urgent lane, ahead of streaming work. A section
 * has at most one mesh job in flight; if it changed after its snapshot was taken, it stays dirty and is rebuilt
 * again.
 */
public class ChunkStreamer {

    private static final Logger log = LoggerFactory.getLogger(ChunkStreamer.class);

    public static final int DEFAULT_RENDER_RADIUS = 6;

    private static final int MAX_GENERATE_FAILURES = 3;

    private static final int MAX_MESH_FAILURES = 3;

    /** A generated column (or null data if it was no longer wanted when the job started). */
    record GenerateResult(ChunkColumn column, ColumnGenerator.GeneratedColumn data) {}

    record GenerateFailure(ChunkColumn column, Throwable error) {}

    /** A column read (or not found) by the store. */
    record LoadResult(ChunkColumn column, WorldStore.LoadOutcome outcome) {}

    /** A built mesh (or null data if the section's column was no longer wanted). */
    /**
     * A built mesh. Both meshes are null if the section's column was no longer wanted.
     *
     * @param data The terrain mesh, or null for a water-only rebuild.
     * @param water The water mesh.
     * */
    record MeshResult(TerrainSection section, int version, int waterVersion, SectionMeshData data,
                      WaterMeshData water, boolean waterOnly) {

        boolean skipped() {
            return data == null && water == null;
        }
    }

    record MeshFailure(TerrainSection section, Throwable error) {}

    private final MarchingCubeWorld world;

    private final ChunkJobs jobs;

    private final MarchingCubesMeshBuilder mesher;

    private final WaterMesher waterMesher = new WaterMesher();

    /** The least time between two water-only rebuilds of a section; flowing water moves in the shader meanwhile. */
    private long waterRemeshIntervalNanos = 150_000_000L;

    /** The least time between rebuilds of a section with moving water: one simulation tick. */
    private long flowingRemeshIntervalNanos = 50_000_000L;

    /** At most this many sections a frame are rebuilt early for moving water. */
    private static final int MAX_FLOWING_REMESHES = 8;

    private final List<TerrainSection> waterCandidates = new ArrayList<>();

    private final SectionMeshUploader uploader;

    /** Where columns are loaded from and saved to, or null to keep nothing. */
    private WorldStore store;

    private int loadingInFlight;

    private int maxLoadInFlight = 32;

    private long columnsSaved;

    private int renderRadius;

    private long resultBudgetNanos = 4_000_000L;

    private long uploadBudgetBytes = 8L << 20;

    private int maxGenerateInFlight;

    private int maxMeshInFlight;

    private int maxCapturesPerFrame = 32;

    private int centerX;

    private int centerZ;

    private boolean hasCenter;

    private boolean targetsDirty = true;

    private final Vector3f facing = new Vector3f(0F, 0F, -1F);

    /** Placeholders waiting to be generated, nearest first. */
    private final List<ChunkColumn> generateQueue = new ArrayList<>();

    private final List<ChunkColumn> meshCandidates = new ArrayList<>();

    private final List<ChunkColumn> unloadScratch = new ArrayList<>();

    private int generatingInFlight;

    private int meshingInFlight;

    private int uploadsLastFrame;

    private long bytesLastFrame;

    private long readyRuleViolations;

    private boolean shutdown;

    public ChunkStreamer(MarchingCubeWorld world, ChunkJobs jobs, MarchingCubesMeshBuilder mesher,
                         SectionMeshUploader uploader, int renderRadius) {
        this.world = world;
        this.jobs = jobs;
        this.mesher = mesher;
        this.uploader = uploader;
        this.renderRadius = Math.max(1, renderRadius);
        int threads = Math.max(1, jobs.getThreads());
        this.maxGenerateInFlight = threads * 2;
        this.maxMeshInFlight = threads * 4;
    }

    /**
     * Moves streaming along by a frame: retargets columns if the camera crossed into another column, applies
     * finished jobs, runs lighting, and submits new generation and mesh jobs.
     *
     * @param cameraPosition The camera's world position.
     * @param cameraFacing The direction the camera faces; columns in front are loaded first when distances tie.
     * */
    public void update(Vector3f cameraPosition, Vector3f cameraFacing) {
        if (shutdown) {
            return;
        }
        facing.set(cameraFacing.x, 0F, cameraFacing.z);
        if (facing.lengthSquared() > 1e-8F) {
            facing.normalize();
        }
        int cx = world.toColumnX(cameraPosition.x);
        int cz = world.toColumnZ(cameraPosition.z);
        if (!hasCenter || cx != centerX || cz != centerZ || targetsDirty) {
            retarget(cx, cz);
        }

        drainResults();
        advanceLighting();
        submitMeshing();
        submitGeneration();
    }

    // --- Targets

    private ColumnState targetFor(int distance) {
        if (distance <= renderRadius) {
            return ColumnState.READY;
        }
        return distance == renderRadius + 1 ? ColumnState.LIT : ColumnState.GENERATED;
    }

    /**
     * @return The radius out to which columns are loaded (generated); columns beyond {@code loadRadius + 1} are
     * unloaded.
     * */
    public int getLoadRadius() {
        return renderRadius + 2;
    }

    private void retarget(int cx, int cz) {
        centerX = cx;
        centerZ = cz;
        hasCenter = true;
        targetsDirty = false;
        int loadRadius = getLoadRadius();

        unloadScratch.clear();
        for (ChunkColumn column : world.getColumns()) {
            int distance = column.getPos().distance(cx, cz);
            boolean outOfRange = distance > loadRadius + 1
                    || (distance > loadRadius && column.getState() == ColumnState.QUEUED);
            if (outOfRange) {
                unloadScratch.add(column);
            } else {
                column.setTarget(targetFor(distance));
                if (column.getState() == ColumnState.READY && distance > renderRadius + 1) {
                    // Two rings out of view: free its meshes. One ring out keeps them, so turning around near a
                    // boundary doesn't rebuild.
                    releaseMeshes(column);
                }
            }
        }
        for (ChunkColumn column : unloadScratch) {
            unload(column);
        }

        for (int x = cx - loadRadius; x <= cx + loadRadius; x++) {
            for (int z = cz - loadRadius; z <= cz + loadRadius; z++) {
                if (world.getColumn(x, z) == null) {
                    ChunkColumn column = world.addPlaceholder(new ColumnPos(x, z));
                    column.setTarget(targetFor(column.getPos().distance(cx, cz)));
                    generateQueue.add(column);
                }
            }
        }
        generateQueue.removeIf(column -> column.getState() != ColumnState.QUEUED
                || world.getColumn(column.getPos().x(), column.getPos().z()) != column);
    }

    /**
     * @return The order columns are worked on in: by distance, and columns in front of the camera first when
     * distances tie.
     * */
    private double priority(ChunkColumn column) {
        int distance = column.getPos().distance(centerX, centerZ);
        float dx = column.getPos().x() - centerX;
        float dz = column.getPos().z() - centerZ;
        float length = (float) Math.sqrt(dx * dx + dz * dz);
        float dot = length < 1e-6F ? 1F : (dx * facing.x + dz * facing.z) / length;
        return distance + (1F - dot) * 0.25F;
    }

    /**
     * READY → LIT: releases the column's meshes. They're built again if it comes back into view.
     * */
    private void releaseMeshes(ChunkColumn column) {
        for (TerrainSection section : column.getSections()) {
            uploader.release(section);
            section.resetMesh();
            world.getDirtySections().remove(section);
        }
        column.resetMeshing();
        column.setState(ColumnState.LIT);
    }

    /**
     * Removes a column from the world, saving it first if it needs it. Nothing touches the column once it is out of
     * the map, so its arrays go to the store without copying.
     * */
    private void unload(ChunkColumn column) {
        generateQueue.remove(column);
        if (column.hasData()) {
            for (TerrainSection section : column.getSections()) {
                uploader.release(section);
            }
            if (store != null && column.needsSave()) {
                store.save(toStored(column, false));
                column.setNeedsSave(false);
                columnsSaved++;
            }
        }
        world.removeColumn(column.getPos());
    }

    private static StoredColumn toStored(ChunkColumn column, boolean copy) {
        TerrainSection[] sections = column.getSections();
        TerrainChunkData[] data = new TerrainChunkData[sections.length];
        for (int s = 0; s < sections.length; s++) {
            data[s] = copy ? sections[s].getData().copy() : sections[s].getData();
        }
        return new StoredColumn(column.getPos(), data, column.getGeneratorVersion(), column.isEdited());
    }

    /**
     * Saves every loaded column that needs it, from copies of its data, so play goes on while the store writes.
     *
     * @return The number of columns saved.
     * */
    public int saveAll() {
        if (store == null) {
            return 0;
        }
        int saved = 0;
        for (ChunkColumn column : world.getColumns()) {
            if (column.hasData() && column.needsSave()) {
                store.save(toStored(column, true));
                column.setNeedsSave(false);
                saved++;
            }
        }
        columnsSaved += saved;
        return saved;
    }

    // --- Loading and generation

    /**
     * QUEUED → LOADING (with a store) or GENERATING (without one), nearest first.
     * */
    private void submitGeneration() {
        if (generateQueue.isEmpty()) {
            return;
        }
        generateQueue.sort(Comparator.comparingDouble(this::priority));
        while (!generateQueue.isEmpty()) {
            if (store != null ? loadingInFlight >= maxLoadInFlight : generatingInFlight >= maxGenerateInFlight) {
                return;
            }
            ChunkColumn column = generateQueue.remove(0);
            if (column.getState() != ColumnState.QUEUED || world.getColumn(column.getPos()) != column) {
                continue;
            }
            if (store != null) {
                column.setState(ColumnState.LOADING);
                loadingInFlight++;
                store.load(column.getPos(), outcome -> jobs.post(new LoadResult(column, outcome)));
            } else {
                submitGenerate(column);
            }
        }
    }

    private void submitGenerate(ChunkColumn column) {
        ColumnGenerator generator = world.getColumnGenerator();
        LightingRules rules = world.getLightingRules();
        float isoLevel = world.getIsoLevel();
        column.setState(ColumnState.GENERATING);
        generatingInFlight++;
        jobs.submit(priority(column), false,
                () -> new GenerateResult(column, column.isWanted()
                        ? generator.generate(column.getPos(), rules, isoLevel) : null),
                error -> new GenerateFailure(column, error));
    }

    /**
     * LOADING → GENERATING: a saved column is lit on a worker; a column that was never saved (or couldn't be read)
     * is generated.
     * */
    private void applyLoaded(LoadResult result) {
        loadingInFlight--;
        ChunkColumn column = result.column();
        if (!isInWorld(column) || column.getState() != ColumnState.LOADING) {
            return;
        }
        StoredColumn stored = result.outcome().column();
        if (stored == null) {
            submitGenerate(column);
            return;
        }
        ColumnGenerator generator = world.getColumnGenerator();
        LightingRules rules = world.getLightingRules();
        float isoLevel = world.getIsoLevel();
        column.setState(ColumnState.GENERATING);
        generatingInFlight++;
        jobs.submit(priority(column), false,
                () -> new GenerateResult(column, column.isWanted()
                        ? generator.prepareLoaded(stored, rules, isoLevel) : null),
                error -> new GenerateFailure(column, error));
    }

    private void applyGenerated(GenerateResult result) {
        generatingInFlight--;
        ChunkColumn column = result.column();
        if (result.data() == null || !isInWorld(column)) {
            return;
        }
        world.insertColumn(result.data());
    }

    private void applyGenerateFailure(GenerateFailure failure) {
        generatingInFlight--;
        ChunkColumn column = failure.column();
        if (!isInWorld(column)) {
            return;
        }
        if (column.generateFailed() < MAX_GENERATE_FAILURES) {
            column.setState(ColumnState.QUEUED);
            generateQueue.add(column);
        } else {
            log.error("Giving up on generating column {} after {} failures", column.getPos(),
                    MAX_GENERATE_FAILURES, failure.error());
            world.removeColumn(column.getPos());
        }
    }

    private boolean isInWorld(ChunkColumn column) {
        return world.getColumn(column.getPos()) == column;
    }

    // --- Lighting

    /**
     * GENERATED → LIT: a column whose target is at least LIT is lit once its eight neighbors have data.
     * */
    private void advanceLighting() {
        WorldLighting lighting = world.getLighting();
        for (ChunkColumn column : world.getColumns()) {
            if (column.getState() != ColumnState.GENERATED || !column.getTarget().isAtLeast(ColumnState.LIT)
                    || (lighting != null && lighting.isPendingLit(column))
                    || !neighborsAtLeast(column, ColumnState.GENERATED)) {
                continue;
            }
            if (lighting == null) {
                column.setState(ColumnState.LIT);
            } else {
                lighting.requestLit(column);
            }
        }
        if (lighting != null) {
            lighting.update();
        }
    }

    private boolean neighborsAtLeast(ChunkColumn column, ColumnState state) {
        int x = column.getPos().x(), z = column.getPos().z();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                ChunkColumn neighbor = world.getColumn(x + dx, z + dz);
                if (neighbor == null || !neighbor.getState().isAtLeast(state)) {
                    return false;
                }
            }
        }
        return true;
    }

    // --- Meshing

    /**
     * @return True if the column's sections may be meshed now: it is lit, it should be (or already is) drawn, and
     * all its neighbors are lit.
     * */
    private boolean isMeshable(ChunkColumn column) {
        ColumnState state = column.getState();
        if (!state.isAtLeast(ColumnState.LIT)) {
            return false;
        }
        if (state != ColumnState.READY && column.getTarget() != ColumnState.READY) {
            return false;
        }
        return neighborsAtLeast(column, ColumnState.LIT);
    }

    private void submitMeshing() {
        int captures = 0;

        // Rebuilds of sections that are already drawn come first: edits the player is looking at.
        Iterator<TerrainSection> dirty = world.getDirtySections().iterator();
        while (dirty.hasNext() && captures < maxCapturesPerFrame && meshingInFlight < maxMeshInFlight) {
            TerrainSection section = dirty.next();
            if (section.isMeshJobInFlight() || !isMeshable(section.getColumn())) {
                // In flight: when it comes back still dirty, it rejoins the set.
                if (section.isMeshJobInFlight()) {
                    dirty.remove();
                }
                continue;
            }
            dirty.remove();
            submitMesh(section, true);
            captures++;
        }

        // Water-only rebuilds, nearest first: sections with moving water every tick (a few a frame), the rest at most
        // every so often.
        long now = System.nanoTime();
        waterCandidates.clear();
        Iterator<TerrainSection> waterDirty = world.getWaterDirtySections().iterator();
        while (waterDirty.hasNext()) {
            TerrainSection section = waterDirty.next();
            if (!section.isWaterDirty()) {
                waterDirty.remove();
                continue;
            }
            long interval = section.isFlowing(now) ? flowingRemeshIntervalNanos : waterRemeshIntervalNanos;
            if (section.isMeshJobInFlight() || section.isDirty() || !isMeshable(section.getColumn())
                    || now - section.getLastWaterMeshNanos() < interval) {
                // A full rebuild (dirty) includes the water; one in flight comes back to this set if needed.
                continue;
            }
            waterCandidates.add(section);
        }
        waterCandidates.sort(Comparator.comparingDouble(section -> priority(section.getColumn())));
        int fastRemeshes = 0;
        for (TerrainSection section : waterCandidates) {
            if (captures >= maxCapturesPerFrame || meshingInFlight >= maxMeshInFlight) {
                break;
            }
            boolean early = now - section.getLastWaterMeshNanos() < waterRemeshIntervalNanos;
            if (early && fastRemeshes >= MAX_FLOWING_REMESHES) {
                continue;
            }
            if (early) {
                fastRemeshes++;
            }
            world.getWaterDirtySections().remove(section);
            submitMesh(section, false, true);
            captures++;
        }

        // First meshes of columns that should be drawn, nearest first.
        meshCandidates.clear();
        for (ChunkColumn column : world.getColumns()) {
            if (column.getState() == ColumnState.LIT && column.getTarget() == ColumnState.READY
                    && neighborsAtLeast(column, ColumnState.LIT)) {
                meshCandidates.add(column);
            }
        }
        meshCandidates.sort(Comparator.comparingDouble(this::priority));
        for (ChunkColumn column : meshCandidates) {
            for (TerrainSection section : column.getSections()) {
                if (captures >= maxCapturesPerFrame || meshingInFlight >= maxMeshInFlight) {
                    return;
                }
                if (!section.isMeshed() && !section.isMeshJobInFlight()) {
                    submitMesh(section, false);
                    captures++;
                }
            }
        }
    }

    private void submitMesh(TerrainSection section, boolean urgent) {
        submitMesh(section, urgent, false);
    }

    /**
     * @param waterOnly True to rebuild only the water mesh (nothing else changed).
     * */
    private void submitMesh(TerrainSection section, boolean urgent, boolean waterOnly) {
        ChunkColumn column = section.getColumn();
        if (!neighborsAtLeast(column, ColumnState.LIT)) {
            readyRuleViolations++;
            assert false : "Meshing " + section + " while a neighbor column is below LIT";
        }
        SectionField field = SectionField.capture(world, section);
        section.setMeshJobInFlight(true);
        meshingInFlight++;
        jobs.submit(priority(column), urgent, () -> {
            if (!column.isWanted()) {
                return new MeshResult(section, field.getEditVersion(), field.getWaterVersion(), null, null,
                        waterOnly);
            }
            return new MeshResult(section, field.getEditVersion(), field.getWaterVersion(),
                    waterOnly ? null : mesher.polygonize(field), waterMesher.build(field), waterOnly);
        }, error -> new MeshFailure(section, error));
    }

    /**
     * @return The bytes uploaded.
     * */
    private long applyMesh(MeshResult result) {
        meshingInFlight--;
        TerrainSection section = result.section();
        ChunkColumn column = section.getColumn();
        if (result.skipped() || !isInWorld(column)
                || (column.getState() != ColumnState.READY && column.getTarget() != ColumnState.READY)) {
            // Unloaded, or moved out of view (its meshes were released) while the job ran.
            section.setMeshJobInFlight(false);
            return 0;
        }
        long waterBytes = uploader.uploadWater(section, result.water());
        section.waterMeshApplied(result.waterVersion(), System.nanoTime());
        if (section.isWaterDirty()) {
            world.getWaterDirtySections().add(section);
        }
        if (result.waterOnly()) {
            if (section.isDirty()) {
                world.getDirtySections().add(section);
            }
            return waterBytes;
        }
        long bytes = waterBytes + uploader.upload(section, result.data());
        boolean first = !section.isMeshed();
        section.meshApplied(result.version(), result.data().isEmpty());
        if (first && column.sectionMeshedForFirstTime() && column.getState() == ColumnState.LIT) {
            column.setState(ColumnState.READY);
        }
        if (section.isDirty()) {
            world.getDirtySections().add(section);
        }
        return bytes;
    }

    private void applyMeshFailure(MeshFailure failure) {
        meshingInFlight--;
        TerrainSection section = failure.section();
        int failures = section.meshFailed();
        if (!isInWorld(section.getColumn())) {
            return;
        }
        if (failures < MAX_MESH_FAILURES) {
            world.getDirtySections().add(section);
        } else {
            log.error("Giving up on meshing {} after {} failures; it is left empty", section, failures,
                    failure.error());
            uploader.release(section);
            boolean first = !section.isMeshed();
            section.meshApplied(section.getEditVersion(), true);
            if (first && section.getColumn().sectionMeshedForFirstTime()
                    && section.getColumn().getState() == ColumnState.LIT) {
                section.getColumn().setState(ColumnState.READY);
            }
        }
    }

    // --- Results

    private void drainResults() {
        long deadline = System.nanoTime() + resultBudgetNanos;
        uploadsLastFrame = 0;
        bytesLastFrame = 0;
        Object result;
        while ((result = jobs.peekResult()) != null) {
            if (result instanceof MeshResult mesh && !mesh.skipped() && bytesLastFrame > 0
                    && bytesLastFrame + (mesh.data() == null ? 0 : mesh.data().byteSize())
                    + mesh.water().byteSize() > uploadBudgetBytes) {
                break;
            }
            jobs.pollResult();
            if (result instanceof GenerateResult generated) {
                applyGenerated(generated);
            } else if (result instanceof MeshResult mesh) {
                long bytes = applyMesh(mesh);
                if (bytes > 0) {
                    uploadsLastFrame++;
                    bytesLastFrame += bytes;
                }
            } else if (result instanceof GenerateFailure failure) {
                applyGenerateFailure(failure);
            } else if (result instanceof LoadResult loaded) {
                applyLoaded(loaded);
            } else if (result instanceof MeshFailure failure) {
                applyMeshFailure(failure);
            } else if (result instanceof ChunkJobs.Completion completion) {
                completion.complete();
            }
            if (System.nanoTime() > deadline) {
                break;
            }
        }
    }

    // --- Lifecycle

    /**
     * Stops the workers, discards pending results, releases every mesh, and hands every column that needs saving to
     * the store. The world is emptied. Close the store afterwards to finish writing.
     * */
    public void shutdown() {
        if (shutdown) {
            return;
        }
        shutdown = true;
        jobs.shutdown();
        for (ChunkColumn column : new ArrayList<>(world.getColumns())) {
            unload(column);
        }
        generateQueue.clear();
        uploader.destroy();
    }

    // --- Settings and stats

    public int getRenderRadius() {
        return renderRadius;
    }

    /**
     * Sets the render radius R in columns; columns are kept loaded out to R + 2.
     * */
    public void setRenderRadius(int renderRadius) {
        this.renderRadius = Math.max(1, renderRadius);
        this.targetsDirty = true;
    }

    public void setResultBudgetNanos(long resultBudgetNanos) {
        this.resultBudgetNanos = resultBudgetNanos;
    }

    public void setUploadBudgetBytes(long uploadBudgetBytes) {
        this.uploadBudgetBytes = uploadBudgetBytes;
    }

    /**
     * Sets the least time between two water-only rebuilds of a section.
     * */
    public void setWaterRemeshIntervalNanos(long waterRemeshIntervalNanos) {
        this.waterRemeshIntervalNanos = Math.max(0, waterRemeshIntervalNanos);
    }

    public void setMaxCapturesPerFrame(int maxCapturesPerFrame) {
        this.maxCapturesPerFrame = Math.max(1, maxCapturesPerFrame);
    }

    /**
     * @return The number of columns in each state.
     * */
    public Map<ColumnState, Integer> countStates() {
        Map<ColumnState, Integer> counts = new EnumMap<>(ColumnState.class);
        for (ColumnState state : ColumnState.values()) {
            counts.put(state, 0);
        }
        for (ChunkColumn column : world.getColumns()) {
            counts.merge(column.getState(), 1, Integer::sum);
        }
        return counts;
    }

    /**
     * @return True when every column has reached its target, nothing is queued or in flight, and every section in
     * view is up to date.
     * */
    public boolean isSettled() {
        if (!generateQueue.isEmpty() || loadingInFlight > 0 || jobs.getInFlight() > 0
                || jobs.getPendingResults() > 0) {
            return false;
        }
        for (TerrainSection section : world.getDirtySections()) {
            // Sections out of view wait (they aren't drawn), so they don't count.
            if (isMeshable(section.getColumn())) {
                return false;
            }
        }
        for (TerrainSection section : world.getWaterDirtySections()) {
            if (section.isWaterDirty() && isMeshable(section.getColumn())) {
                return false;
            }
        }
        WorldLighting lighting = world.getLighting();
        if (lighting != null && (lighting.getQueuedNodes() > 0 || lighting.getPendingLitCount() > 0)) {
            return false;
        }
        for (ChunkColumn column : world.getColumns()) {
            if (!column.getState().isAtLeast(column.getTarget())) {
                return false;
            }
        }
        return true;
    }

    /**
     * @return The bytes of grid data held by loaded columns.
     * */
    public long estimateDataBytes() {
        long bytes = 0;
        for (ChunkColumn column : world.getColumns()) {
            if (column.hasData()) {
                for (TerrainSection section : column.getSections()) {
                    bytes += section.getData().estimatedBytes();
                }
            }
        }
        return bytes;
    }

    public int getGenerateQueueLength() {
        return generateQueue.size();
    }

    /**
     * Sets where columns are loaded from and saved to: a QUEUED column is read from the store, and generated only if
     * it was never saved. Columns that need saving are saved when they unload, and by {@link #saveAll()}. Set it
     * before the first update. The streamer doesn't close the store.
     * */
    public void setStore(WorldStore store) {
        this.store = store;
    }

    public WorldStore getStore() {
        return store;
    }

    /**
     * @return How many columns within the radius of a column (Chebyshev) are {@link ColumnState#READY}, e.g. to
     * show loading progress around the player.
     * */
    public int countReadyAround(int columnX, int columnZ, int radius) {
        int ready = 0;
        for (int x = columnX - radius; x <= columnX + radius; x++) {
            for (int z = columnZ - radius; z <= columnZ + radius; z++) {
                ChunkColumn column = world.getColumn(x, z);
                if (column != null && column.getState() == ColumnState.READY) {
                    ready++;
                }
            }
        }
        return ready;
    }

    public int getLoadingInFlight() {
        return loadingInFlight;
    }

    /**
     * @return The number of columns handed to the store for saving.
     * */
    public long getColumnsSaved() {
        return columnsSaved;
    }

    public int getGeneratingInFlight() {
        return generatingInFlight;
    }

    public int getMeshingInFlight() {
        return meshingInFlight;
    }

    public int getUploadsLastFrame() {
        return uploadsLastFrame;
    }

    public long getBytesLastFrame() {
        return bytesLastFrame;
    }

    /**
     * @return How many times a section was meshed while a neighbor column was below LIT. Always 0 unless the ready
     * rule is broken.
     * */
    public long getReadyRuleViolations() {
        return readyRuleViolations;
    }

    public ChunkJobs getJobs() {
        return jobs;
    }

    public MarchingCubeWorld getWorld() {
        return world;
    }
}
