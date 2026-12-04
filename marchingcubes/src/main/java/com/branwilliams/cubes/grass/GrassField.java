package com.branwilliams.cubes.grass;

import com.branwilliams.bundi.engine.shape.AABB3f;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import com.branwilliams.cubes.world.ChunkColumn;
import com.branwilliams.cubes.world.ChunkJobs;
import com.branwilliams.cubes.world.ColumnState;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import com.branwilliams.cubes.world.SectionField;
import com.branwilliams.cubes.world.TerrainSection;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The grass around the camera: which sections have it, building it on the chunk workers, and letting it go. Owned by
 * the main thread.
 * <br/><br/>
 * Sections near the camera (within {@link GrassSettings#BUILD_DISTANCE}) that are drawn get grass. Building copies
 * the section's points ({@link SectionField#capture}) on the main thread, then polygonizes and scatters on a worker
 * ({@link GrassScatter}); the result comes back through the streamer's result queue as a {@link ChunkJobs.Completion}
 * and is uploaded here. A section that is edited is rebuilt (its edit version changed), its old grass drawn until the
 * new grass arrives. Sections beyond {@link GrassSettings#RELEASE_DISTANCE}, or no longer drawn, lose their grass.
 */
public final class GrassField {

    private static final Logger log = LoggerFactory.getLogger(GrassField.class);

    /** Streaming work (priorities are distances in columns) runs ahead of new grass. */
    private static final double PRIORITY_OFFSET = 1000.0;

    private final MarchingCubeWorld world;

    private final ChunkJobs jobs;

    private final NormalMode normalMode;

    /** What grows on each material. */
    private final GrassPalette palette;

    private final Map<TerrainSection, GrassPatch> patches = new HashMap<>();

    private final Set<TerrainSection> inFlight = new HashSet<>();

    private final List<TerrainSection> candidates = new ArrayList<>();

    private final Map<TerrainSection, Float> distances = new HashMap<>();

    /** One scratch mesh per worker thread. */
    private final ThreadLocal<MeshData> scratch = ThreadLocal.withInitial(MeshData::new);

    private int maxCapturesPerFrame = 2;

    private int maxInFlight = 6;

    private boolean destroyed;

    private long builds;

    public GrassField(MarchingCubeWorld world, ChunkJobs jobs, GrassPalette palette, NormalMode normalMode) {
        this.world = world;
        this.jobs = jobs;
        this.palette = palette;
        this.normalMode = normalMode;
    }

    /**
     * Lets go of grass that is too far or no longer drawn, and starts building grass that is missing or out of date,
     * nearest first.
     * */
    public void update(Vector3f camera) {
        if (destroyed) {
            return;
        }
        Iterator<Map.Entry<TerrainSection, GrassPatch>> it = patches.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<TerrainSection, GrassPatch> entry = it.next();
            TerrainSection section = entry.getKey();
            if (!isDrawn(section) || distance(section.getBounds(), camera) > GrassSettings.RELEASE_DISTANCE) {
                entry.getValue().destroy();
                it.remove();
            }
        }

        candidates.clear();
        distances.clear();
        for (ChunkColumn column : world.getColumns()) {
            if (column.getState() != ColumnState.READY || column.getTarget() != ColumnState.READY
                    || column.getSections() == null) {
                continue;
            }
            // The whole column is out of reach if its footprint is.
            TerrainSection first = column.getSections()[0];
            float dx = Math.max(0F, Math.max(first.getBounds().getMinX() - camera.x,
                    camera.x - first.getBounds().getMaxX()));
            float dz = Math.max(0F, Math.max(first.getBounds().getMinZ() - camera.z,
                    camera.z - first.getBounds().getMaxZ()));
            if (dx * dx + dz * dz > GrassSettings.BUILD_DISTANCE * GrassSettings.BUILD_DISTANCE) {
                continue;
            }
            for (TerrainSection section : column.getSections()) {
                if (section.getMesh() == null || inFlight.contains(section)) {
                    continue;
                }
                GrassPatch patch = patches.get(section);
                if (patch != null && patch.getVersion() == section.getEditVersion()) {
                    continue;
                }
                float distance = distance(section.getBounds(), camera);
                if (distance <= GrassSettings.BUILD_DISTANCE) {
                    candidates.add(section);
                    distances.put(section, distance);
                }
            }
        }
        if (candidates.isEmpty()) {
            return;
        }
        candidates.sort(Comparator.comparingDouble(distances::get));
        int captures = 0;
        for (TerrainSection section : candidates) {
            if (captures >= maxCapturesPerFrame || inFlight.size() >= maxInFlight) {
                break;
            }
            // Rebuilds of grass the player can see (an edit) run ahead of everything else.
            boolean edit = patches.containsKey(section);
            submit(section, distances.get(section), edit);
            captures++;
        }
    }

    private void submit(TerrainSection section, float distance, boolean urgent) {
        SectionField field = SectionField.capture(world, section);
        int version = field.getEditVersion();
        inFlight.add(section);
        jobs.submit(PRIORITY_OFFSET + distance, urgent, () -> new Built(section, version, build(field)),
                error -> new Built(section, version, null));
    }

    /**
     * Polygonizes the snapshot and scatters grass over it. Runs on a worker.
     * */
    private GrassPatchData build(SectionField field) {
        MeshData mesh = MarchingCubesPolygonizer.polygonize(field::density, field::solidMaterial, field::light,
                0, field.getMinCellY(), 0, field.getCellsX(), field.getCellsY(), field.getCellsZ(),
                field.getCubeSize(), field.getIsoLevel(), normalMode, false, scratch.get());
        float cubeSize = field.getCubeSize();
        TerrainSection section = field.getSection();
        return GrassScatter.scatter(mesh, palette, section.getOriginX(), section.getOriginY(),
                section.getOriginZ(), cubeSize, field.getCellsX(), field.getCellsY(), field.getCellsZ(),
                (x, y, z) -> {
                    // Under water: the first point above the root holds water.
                    int gx = Math.round(x / cubeSize), gy = (int) Math.floor(y / cubeSize) + 1;
                    int gz = Math.round(z / cubeSize);
                    return field.contains(gx, gy, gz) && field.water(gx, gy, gz) >= TerrainChunkData.WATER_FULL / 2;
                });
    }

    /**
     * Uploads built grass. A failed build leaves the section bare until it is edited, rather than retrying forever.
     * */
    private void apply(Built built) {
        TerrainSection section = built.section();
        inFlight.remove(section);
        if (destroyed || !isDrawn(section)) {
            return;
        }
        GrassPatch patch = patches.get(section);
        if (patch == null) {
            float cubeSize = world.getCubeSize();
            patch = new GrassPatch(section.getOriginX() * cubeSize, section.getOriginY() * cubeSize,
                    section.getOriginZ() * cubeSize);
            patches.put(section, patch);
        }
        GrassPatchData data = built.data();
        if (data == null) {
            log.warn("Unable to build grass for {}; it stays bare until edited", section);
            data = GrassPatchData.empty();
        }
        patch.upload(data, built.version());
        builds++;
    }

    /**
     * @return True if the section is in the world and drawn.
     * */
    private boolean isDrawn(TerrainSection section) {
        ChunkColumn column = section.getColumn();
        return section.getMesh() != null && column.getTarget() == ColumnState.READY
                && world.getColumn(column.getPos()) == column;
    }

    /**
     * @return The distance from the point to the nearest point of the box, 0 inside it.
     * */
    static float distance(AABB3f box, Vector3f point) {
        float dx = Math.max(0F, Math.max(box.getMinX() - point.x, point.x - box.getMaxX()));
        float dy = Math.max(0F, Math.max(box.getMinY() - point.y, point.y - box.getMaxY()));
        float dz = Math.max(0F, Math.max(box.getMinZ() - point.z, point.z - box.getMaxZ()));
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Visits the patches that have clumps.
     * */
    public void forEachPatch(Consumer<GrassPatch> visitor) {
        for (GrassPatch patch : patches.values()) {
            if (patch.hasClumps()) {
                visitor.accept(patch);
            }
        }
    }

    public int getPatchCount() {
        return patches.size();
    }

    public int getInFlight() {
        return inFlight.size();
    }

    /**
     * @return The grass bytes on the GPU.
     * */
    public long getByteSize() {
        long bytes = 0;
        for (GrassPatch patch : patches.values()) {
            bytes += patch.getByteSize();
        }
        return bytes;
    }

    public long getBuilds() {
        return builds;
    }

    /**
     * Releases every patch. Builds still in flight are ignored when they come back.
     * */
    public void destroy() {
        destroyed = true;
        for (GrassPatch patch : patches.values()) {
            patch.destroy();
        }
        patches.clear();
        inFlight.clear();
    }

    /**
     * Grass built on a worker, applied when the streamer drains it.
     */
    private final class Built implements ChunkJobs.Completion {

        private final TerrainSection section;

        private final int version;

        /** The grass, or null if building failed. */
        private final GrassPatchData data;

        Built(TerrainSection section, int version, GrassPatchData data) {
            this.section = section;
            this.version = version;
            this.data = data;
        }

        TerrainSection section() {
            return section;
        }

        int version() {
            return version;
        }

        GrassPatchData data() {
            return data;
        }

        @Override
        public void complete() {
            apply(this);
        }
    }
}
