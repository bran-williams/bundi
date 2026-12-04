package com.branwilliams.cubes.world;

import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.shader.modular.Renderable;
import com.branwilliams.bundi.engine.util.PackedLight;
import com.branwilliams.cubes.lighting.LightAccess;
import com.branwilliams.cubes.lighting.LightingRules;
import com.branwilliams.cubes.lighting.WorldLighting;
import com.branwilliams.cubes.math.RaycastResult;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.terrain.TerrainGenerator;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import com.branwilliams.cubes.utils.MarchingCubesRaycaster;
import com.branwilliams.cubes.water.WaterAccess;
import com.branwilliams.cubes.water.WaterSimulation;
import org.joml.Vector3f;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * An unbounded XZ grid of {@link ChunkColumn}s, each a fixed stack of {@link TerrainSection}s, holding a density, a
 * material and a light level per grid point. Owned by the main thread.
 * <br/><br/>
 * Grid coordinates are integers: grid point (x, y, z) sits at world position (x, y, z) * cubeSize. Points in columns
 * that aren't loaded, and points above or below the world, read as empty air; writes to them are ignored. Seams
 * between loaded and unloaded columns are kept correct by the streamer's ready rule, not here: nothing is meshed
 * until its neighbors are final.
 * <br/><br/>
 * Columns are loaded and unloaded by a {@link ChunkStreamer}, or directly with {@link #loadColumn} (tests and tools).
 */
public class MarchingCubeWorld {

    /** How far below the iso level empty space outside the world is. */
    public static final float OUTSIDE_OFFSET = 1F;

    private final WorldProperties properties;

    private final ColumnGenerator columnGenerator;

    private final ColumnMap columns = new ColumnMap();

    /** Sections that have been meshed and are out of date. */
    private final Set<TerrainSection> dirtySections = new LinkedHashSet<>();

    private WorldLighting lighting;

    private WaterSimulation water;

    /** Meshed sections whose water changed (and nothing else); rebuilt in a slower lane than edits. */
    private final Set<TerrainSection> waterDirtySections = new LinkedHashSet<>();

    private Material terrainMaterial;

    private NormalMode raycastNormalMode = NormalMode.GRADIENT;

    /** The material of solid points that have none. */
    private int defaultMaterial = 1;

    /** The version of the generator new columns are generated with; saved with each column. */
    private int generatorVersion;

    public MarchingCubeWorld(WorldProperties properties, TerrainGenerator generator) {
        this.properties = properties;
        this.columnGenerator = new ColumnGenerator(generator, properties);
    }

    // --- Columns

    /**
     * Generates a column on this thread and puts it in the world as {@link ColumnState#GENERATED}. Does nothing if
     * the column already has data.
     *
     * @return The column.
     * */
    public ChunkColumn loadColumn(int columnX, int columnZ) {
        ChunkColumn existing = columns.get(columnX, columnZ);
        if (existing != null && existing.hasData()) {
            return existing;
        }
        ColumnPos pos = new ColumnPos(columnX, columnZ);
        return insertColumn(columnGenerator.generate(pos, getLightingRules(), getIsoLevel()));
    }

    /**
     * Loads a square of columns on this thread, centered on a column, and brings them to {@link ColumnState#LIT}
     * (exchanging light across their borders). For tests and tools; the streamer loads columns in the background.
     * */
    public void loadArea(int centerX, int centerZ, int radius) {
        for (int x = centerX - radius; x <= centerX + radius; x++) {
            for (int z = centerZ - radius; z <= centerZ + radius; z++) {
                loadColumn(x, z);
            }
        }
        for (int x = centerX - radius; x <= centerX + radius; x++) {
            for (int z = centerZ - radius; z <= centerZ + radius; z++) {
                ChunkColumn column = columns.get(x, z);
                if (column.getState() != ColumnState.GENERATED) {
                    continue;
                }
                if (lighting != null) {
                    lighting.requestLit(column);
                } else {
                    column.setState(ColumnState.LIT);
                }
            }
        }
        if (lighting != null) {
            lighting.runToCompletion();
        }
    }

    /**
     * Publishes a generated column to the world, as {@link ColumnState#GENERATED}. Replaces a queued placeholder at
     * the same position, keeping its streaming state (wanted, target).
     *
     * @return The column now in the world.
     * */
    public ChunkColumn insertColumn(ColumnGenerator.GeneratedColumn generated) {
        ColumnPos pos = generated.pos();
        ChunkColumn column = columns.get(pos);
        if (column == null) {
            column = new ChunkColumn(pos);
            columns.put(column);
        }
        if (column.hasData()) {
            throw new IllegalStateException("Column " + pos + " already has data");
        }
        // Rules are immutable and replaced when they change, so identity tells whether they changed.
        if (lighting != null && lighting.getRules() != generated.rules()) {
            // Lit with other rules (e.g. the iso level changed while it was generating): light it again.
            WorldLighting.relightColumn(generated, lighting.getRules());
        }

        TerrainChunkData[] data = generated.sections();
        TerrainSection[] sections = new TerrainSection[data.length];
        int sizeX = properties.getSectionDimensions().x;
        int sizeY = properties.getSectionDimensions().y;
        int sizeZ = properties.getSectionDimensions().z;
        for (int s = 0; s < data.length; s++) {
            sections[s] = new TerrainSection(column, s, data[s], pos.x() * sizeX, s * sizeY, pos.z() * sizeZ,
                    getCubeSize(), terrainMaterial);
        }
        column.setData(sections, generated.heightmap());
        column.setState(ColumnState.GENERATED);
        // A column read from the save and left unchanged is never written back.
        column.setNeedsSave(!generated.fromDisk());
        column.setEdited(generated.edited());
        column.setGeneratorVersion(generated.fromDisk() ? generated.generatorVersion() : generatorVersion);

        // Neighbors that already have meshes might have been built against older data in this position (it was
        // unloaded and generated again), so they're rebuilt.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                ChunkColumn neighbor = columns.get(pos.x() + dx, pos.z() + dz);
                if (neighbor != null && neighbor != column && neighbor.getState() == ColumnState.READY) {
                    for (TerrainSection section : neighbor.getSections()) {
                        markSectionDirty(section, false);
                    }
                }
            }
        }
        if (water != null) {
            wakeColumnWater(column);
            forEachSpring(column, water::addSpring);
        }
        if (waterListener != null) {
            waterListener.columnLoaded(column);
        }
        return column;
    }

    /**
     * Told when a point's water changes, and when a column's water arrives.
     * */
    public interface WaterListener {

        void waterChanged(int x, int y, int z, int previous, int amount);

        void columnLoaded(ChunkColumn column);
    }

    private WaterListener waterListener;

    public void setWaterListener(WaterListener waterListener) {
        this.waterListener = waterListener;
    }

    /**
     * Visits a column's springs, in grid coordinates.
     * */
    private void forEachSpring(ChunkColumn column, SpringVisitor visitor) {
        int sizeX = properties.getSectionDimensions().x;
        int sizeY = properties.getSectionDimensions().y;
        int sizeZ = properties.getSectionDimensions().z;
        TerrainSection[] sections = column.getSections();
        for (int s = 0; s < sections.length; s++) {
            TerrainChunkData data = sections[s].getData();
            for (int index : data.getSprings()) {
                visitor.visit(column.getPos().x() * sizeX + data.indexX(index), s * sizeY + data.indexY(index),
                        column.getPos().z() * sizeZ + data.indexZ(index));
            }
        }
    }

    private interface SpringVisitor {
        void visit(int x, int y, int z);
    }

    /**
     * Makes an open point a spring (a source that refills every tick), saved with its column.
     *
     * @return False if the point has no data, isn't open, or already is one.
     * */
    public boolean addSpring(int gridX, int gridY, int gridZ) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null || !isWaterOpen(gridX, gridY, gridZ) || !section.getData().addSpring(
                properties.localX(gridX), properties.localY(gridY), properties.localZ(gridZ))) {
            return false;
        }
        section.getColumn().setNeedsSave(true);
        if (water != null) {
            water.addSpring(gridX, gridY, gridZ);
        }
        return true;
    }

    /**
     * @return False if the point wasn't a spring.
     * */
    public boolean removeSpring(int gridX, int gridY, int gridZ) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null || !section.getData().removeSpring(properties.localX(gridX), properties.localY(gridY),
                properties.localZ(gridZ))) {
            return false;
        }
        section.getColumn().setNeedsSave(true);
        if (water != null) {
            water.removeSpring(gridX, gridY, gridZ);
        }
        return true;
    }

    /**
     * Wakes the water that could move in a column that just loaded, and in its neighbors' faces against it, so water
     * that was flowing when it was saved, or that meets new space at the border, carries on. Calm water stays asleep;
     * a section full of water is only checked where it meets something that isn't.
     * */
    private void wakeColumnWater(ChunkColumn column) {
        int sizeX = properties.getSectionDimensions().x;
        int sizeY = properties.getSectionDimensions().y;
        int sizeZ = properties.getSectionDimensions().z;
        int originX = column.getPos().x() * sizeX, originZ = column.getPos().z() * sizeZ;
        TerrainSection[] sections = column.getSections();
        for (int s = 0; s < sections.length; s++) {
            TerrainChunkData data = sections[s].getData();
            if (data.isDry()) {
                continue;
            }
            boolean uniform = data.isUniformWater();
            for (int x = 0; x < sizeX; x++) {
                for (int y = 0; y < sizeY; y++) {
                    for (int z = 0; z < sizeZ; z++) {
                        boolean face = x == 0 || y == 0 || z == 0 || x == sizeX - 1 || y == sizeY - 1
                                || z == sizeZ - 1;
                        if ((uniform && !face) || data.getWater(x, y, z) == 0) {
                            continue;
                        }
                        int gx = originX + x, gy = s * sizeY + y, gz = originZ + z;
                        if (!isWaterOpen(gx, gy, gz)) {
                            // Saved under another iso level: the point is ground now.
                            water.opacityChanged(gx, gy, gz, true);
                        } else if (water.couldMove(gx, gy, gz)) {
                            water.wake(gx, gy, gz);
                        }
                    }
                }
            }
        }
        // The neighbors' points facing this column.
        int height = properties.getWorldHeight();
        for (int t = 0; t < Math.max(sizeX, sizeZ); t++) {
            for (int y = 0; y < height; y++) {
                if (t < sizeZ) {
                    wakeIfMovable(originX - 1, y, originZ + t);
                    wakeIfMovable(originX + sizeX, y, originZ + t);
                }
                if (t < sizeX) {
                    wakeIfMovable(originX + t, y, originZ - 1);
                    wakeIfMovable(originX + t, y, originZ + sizeZ);
                }
            }
        }
    }

    private void wakeIfMovable(int x, int y, int z) {
        if (getWater(x, y, z) > 0 && water.couldMove(x, y, z)) {
            water.wake(x, y, z);
        }
    }

    /**
     * Puts a placeholder for a column that is waiting to be generated.
     * */
    public ChunkColumn addPlaceholder(ColumnPos pos) {
        ChunkColumn column = new ChunkColumn(pos);
        columns.put(column);
        return column;
    }

    /**
     * Removes a column from the world. Its meshes must be released first.
     * */
    public ChunkColumn removeColumn(ColumnPos pos) {
        if (water != null) {
            // The water's moves are applied at the end of a tick; finish it while the column is still here.
            water.completeTick();
        }
        ChunkColumn column = columns.remove(pos);
        if (column != null && water != null && column.hasData()) {
            forEachSpring(column, water::removeSpring);
        }
        if (column != null) {
            column.setWanted(false);
            column.setState(ColumnState.ABSENT);
            if (column.hasData()) {
                for (TerrainSection section : column.getSections()) {
                    dirtySections.remove(section);
                    waterDirtySections.remove(section);
                }
            }
            if (lighting != null) {
                lighting.columnRemoved(column);
            }
        }
        return column;
    }

    public ChunkColumn getColumn(int columnX, int columnZ) {
        return columns.get(columnX, columnZ);
    }

    public ChunkColumn getColumn(ColumnPos pos) {
        return columns.get(pos);
    }

    /**
     * @return The column containing the grid point, or null if none is in the world (in any state).
     * */
    public ChunkColumn getColumnAtGrid(int gridX, int gridZ) {
        return columns.get(properties.sectionX(gridX), properties.sectionZ(gridZ));
    }

    public Collection<ChunkColumn> getColumns() {
        return columns.values();
    }

    public ColumnMap getColumnMap() {
        return columns;
    }

    /**
     * @return The section at section coordinates, or null if it has no data.
     * */
    public TerrainSection getSection(int sectionX, int sectionY, int sectionZ) {
        ChunkColumn column = columns.get(sectionX, sectionZ);
        return column == null ? null : column.getSection(sectionY);
    }

    /**
     * @return The section containing the grid point, or null if it has no data.
     * */
    public TerrainSection getSectionAtGrid(int gridX, int gridY, int gridZ) {
        if (gridY < 0 || gridY >= properties.getWorldHeight()) {
            return null;
        }
        ChunkColumn column = getColumnAtGrid(gridX, gridZ);
        return column == null ? null : column.getSection(properties.sectionY(gridY));
    }

    /**
     * Visits every section with a mesh to draw: those in columns the streamer wants drawn (target
     * {@link ColumnState#READY}). Columns that drifted out of range keep their meshes for a while, but aren't drawn.
     * */
    public void forEachDrawableSection(Consumer<? super Renderable> visitor) {
        for (ChunkColumn column : columns.values()) {
            TerrainSection[] sections = column.getSections();
            if (sections == null || column.getTarget() != ColumnState.READY) {
                continue;
            }
            for (TerrainSection section : sections) {
                if (section.getMesh() != null) {
                    visitor.accept(section);
                }
            }
        }
    }

    /**
     * Visits every section with a water mesh to draw, in columns the streamer wants drawn.
     * */
    public void forEachWaterSection(Consumer<? super TerrainSection> visitor) {
        for (ChunkColumn column : columns.values()) {
            TerrainSection[] sections = column.getSections();
            if (sections == null || column.getTarget() != ColumnState.READY) {
                continue;
            }
            for (TerrainSection section : sections) {
                if (section.getWaterMesh() != null) {
                    visitor.accept(section);
                }
            }
        }
    }

    // --- Grid data

    /**
     * @return True if the grid point is in a column with data, between the world's bottom and top.
     * */
    public boolean isInside(int gridX, int gridY, int gridZ) {
        return getSectionAtGrid(gridX, gridY, gridZ) != null;
    }

    /**
     * @return The density at the grid point; empty space where there is no data.
     * */
    public float getDensity(int gridX, int gridY, int gridZ) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null) {
            return outsideDensity(getIsoLevel());
        }
        return section.getData().getDensity(properties.localX(gridX), properties.localY(gridY),
                properties.localZ(gridZ));
    }

    /**
     * @return The density of points without data: {@link #OUTSIDE_OFFSET} below the iso level, rounded to what a
     * section can store, so snapshots ({@link SectionField}) and the live world agree exactly.
     * */
    public static float outsideDensity(float isoLevel) {
        return TerrainChunkData.decodeDensity(TerrainChunkData.encodeDensity(isoLevel - OUTSIDE_OFFSET));
    }

    /**
     * Sets the density at a grid point with data, and tells lighting if the point turned solid or empty. Marks no
     * meshes dirty; see {@link #markDirtyAround}.
     * */
    public void setDensity(int gridX, int gridY, int gridZ, float density) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null) {
            return;
        }
        int lx = properties.localX(gridX), ly = properties.localY(gridY), lz = properties.localZ(gridZ);
        TerrainChunkData data = section.getData();
        boolean wasSolid = data.getDensity(lx, ly, lz) >= getIsoLevel();
        data.setDensity(lx, ly, lz, density);
        section.getColumn().markEdited();
        boolean solid = data.getDensity(lx, ly, lz) >= getIsoLevel();
        if (water != null && solid != wasSolid) {
            water.opacityChanged(gridX, gridY, gridZ, solid);
        }
        if (lighting != null && solid != wasSolid) {
            lighting.opacityChanged(gridX, gridY, gridZ, solid);
        }
    }

    /**
     * @return The material id stored at the grid point (also kept while it is empty), or air where there is no data.
     * */
    public int getMaterial(int gridX, int gridY, int gridZ) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null) {
            return TerrainChunkData.AIR;
        }
        return section.getData().getMaterial(properties.localX(gridX), properties.localY(gridY),
                properties.localZ(gridZ));
    }

    /**
     * @return The material of a solid grid point, falling back to the default material if it has none.
     * */
    public int getSolidMaterial(int gridX, int gridY, int gridZ) {
        int material = getMaterial(gridX, gridY, gridZ);
        return material == TerrainChunkData.AIR ? defaultMaterial : material;
    }

    /**
     * Sets the material at a grid point with data, and tells lighting if a solid point's emission changed. Marks no
     * meshes dirty; see {@link #markDirtyAround}.
     * */
    public void setMaterial(int gridX, int gridY, int gridZ, int material) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null) {
            return;
        }
        int lx = properties.localX(gridX), ly = properties.localY(gridY), lz = properties.localZ(gridZ);
        TerrainChunkData data = section.getData();
        int old = data.getMaterial(lx, ly, lz);
        if (old == material) {
            return;
        }
        data.setMaterial(lx, ly, lz, material);
        section.getColumn().markEdited();
        if (lighting != null && lighting.getRules().emission(old) != lighting.getRules().emission(material)
                && data.getDensity(lx, ly, lz) >= getIsoLevel()) {
            lighting.emissionChanged(gridX, gridY, gridZ);
        }
    }

    /**
     * @return True if the grid point is solid.
     * */
    public boolean isSolid(int gridX, int gridY, int gridZ) {
        return getDensity(gridX, gridY, gridZ) >= getIsoLevel();
    }

    /**
     * @return The packed light at the grid point: full sky above the world, {@link LightAccess#ABSENT} where there is
     * no data (below the world, or in a column without data).
     * */
    public int getLight(int gridX, int gridY, int gridZ) {
        if (gridY >= properties.getWorldHeight()) {
            ChunkColumn column = getColumnAtGrid(gridX, gridZ);
            return column != null && column.hasData() ? PackedLight.FULL_SKY : LightAccess.ABSENT;
        }
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null) {
            return LightAccess.ABSENT;
        }
        return section.getData().getLight(properties.localX(gridX), properties.localY(gridY),
                properties.localZ(gridZ));
    }

    /**
     * Sets the light at a grid point with data, and marks the meshes that read it dirty.
     * */
    public void setLight(int gridX, int gridY, int gridZ, int packedLight) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null) {
            return;
        }
        int lx = properties.localX(gridX), ly = properties.localY(gridY), lz = properties.localZ(gridZ);
        TerrainChunkData data = section.getData();
        if (data.getLight(lx, ly, lz) == packedLight) {
            return;
        }
        data.setLight(lx, ly, lz, packedLight);
        markSectionDirty(section, true);
        // Points near a border are also read by the neighbors' meshes.
        if (lx < 2 || ly < 2 || lz < 2 || lx >= properties.getSectionDimensions().x - 2
                || ly >= properties.getSectionDimensions().y - 2 || lz >= properties.getSectionDimensions().z - 2) {
            markDirtyAround(gridX, gridY, gridZ, true);
        }
    }

    // --- Water

    /**
     * @return The water at the grid point, or {@link WaterAccess#ABSENT} where there is no data (or above the world).
     * */
    public int getWater(int gridX, int gridY, int gridZ) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null) {
            return WaterAccess.ABSENT;
        }
        return section.getData().getWater(properties.localX(gridX), properties.localY(gridY),
                properties.localZ(gridZ));
    }

    /**
     * @return How full the point's cell is, 0 to 1 (compressed water counts as 1); 0 where there is no data.
     * */
    public float getWaterFraction(int gridX, int gridY, int gridZ) {
        int amount = getWater(gridX, gridY, gridZ);
        return amount <= 0 ? 0F : Math.min(1F, amount / (float) TerrainChunkData.WATER_FULL);
    }

    /**
     * @return True if the point can hold water: it has data and is empty.
     * */
    public boolean isWaterOpen(int gridX, int gridY, int gridZ) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        return section != null && section.getData().getDensity(properties.localX(gridX), properties.localY(gridY),
                properties.localZ(gridZ)) < getIsoLevel();
    }

    /**
     * Sets the water at a grid point with data, and marks the water meshes that read it dirty. Doesn't wake the
     * simulation; see {@link WaterSimulation#wakeAround}.
     * */
    public void setWater(int gridX, int gridY, int gridZ, int amount) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null) {
            return;
        }
        int lx = properties.localX(gridX), ly = properties.localY(gridY), lz = properties.localZ(gridZ);
        TerrainChunkData data = section.getData();
        int previous = data.getWater(lx, ly, lz);
        if (previous == amount) {
            return;
        }
        data.setWater(lx, ly, lz, amount);
        if (waterListener != null) {
            waterListener.waterChanged(gridX, gridY, gridZ, previous, amount);
        }
        section.getColumn().setNeedsSave(true);
        markWaterDirtyAround(gridX, gridY, gridZ);
    }

    /**
     * Marks the water meshes that read a point dirty: its section's, and its neighbors' if it is near a border.
     * */
    public void markWaterDirtyAround(int gridX, int gridY, int gridZ) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section == null) {
            return;
        }
        int lx = properties.localX(gridX), ly = properties.localY(gridY), lz = properties.localZ(gridZ);
        markWaterDirty(section);
        // Points near a border are also read by the neighbors' water meshes.
        if (lx < 2 || ly < 2 || lz < 2 || lx >= properties.getSectionDimensions().x - 2
                || ly >= properties.getSectionDimensions().y - 2 || lz >= properties.getSectionDimensions().z - 2) {
            int maxSectionY = properties.getHeightInSections() - 1;
            for (int sx = properties.sectionX(gridX - 2); sx <= properties.sectionX(gridX + 2); sx++) {
                for (int sz = properties.sectionZ(gridZ - 2); sz <= properties.sectionZ(gridZ + 2); sz++) {
                    ChunkColumn column = columns.get(sx, sz);
                    if (column == null || !column.hasData()) {
                        continue;
                    }
                    int minY = Math.max(0, properties.sectionY(gridY - 2));
                    int maxY = Math.min(maxSectionY, properties.sectionY(gridY + 2));
                    for (int sy = minY; sy <= maxY; sy++) {
                        markWaterDirty(column.getSection(sy));
                    }
                }
            }
        }
    }

    /**
     * Marks a section's water mesh out of date.
     * */
    /**
     * Notes that water at a point is moving (or recently landed), so its section's water mesh is rebuilt often.
     * */
    public void markFlowing(int gridX, int gridY, int gridZ, long untilNanos) {
        TerrainSection section = getSectionAtGrid(gridX, gridY, gridZ);
        if (section != null) {
            section.setFlowingUntilNanos(untilNanos);
        }
    }

    public void markWaterDirty(TerrainSection section) {
        section.markWaterDirty();
        if (section.isMeshed()) {
            waterDirtySections.add(section);
        }
    }

    /**
     * @return Meshed sections whose water mesh is out of date.
     * */
    public Set<TerrainSection> getWaterDirtySections() {
        return waterDirtySections;
    }

    /**
     * Intersects a ray with the water surface (where cells are at least half full).
     *
     * @return The hit, or null.
     * */
    public RaycastResult raycastWater(Vector3f origin, Vector3f direction, float distance) {
        MarchingCubesRaycaster.Hit hit = MarchingCubesRaycaster.raycast(this::getWaterFraction, (x, y, z) -> 0,
                getCubeSize(), 0.5F, origin, direction, distance, NormalMode.GRADIENT);
        return hit == null ? null
                : new RaycastResult(hit.position(), hit.normal(), hit.cell(), hit.distance(), 0);
    }

    public WaterSimulation getWater() {
        return water;
    }

    /**
     * Sets the simulation that terrain edits and loading columns report to, or null for still water.
     * */
    public void setWater(WaterSimulation water) {
        this.water = water;
    }

    // --- Dirty tracking

    /**
     * Marks every section whose mesh reads the grid point as dirty, as an urgent (edit) rebuild. A section's cells
     * read the points up to one past its far edge, and its gradients one further on each side, so a point near a
     * border affects its neighbors.
     * */
    public void markDirtyAround(int gridX, int gridY, int gridZ) {
        markDirtyAround(gridX, gridY, gridZ, true);
    }

    public void markDirtyAround(int gridX, int gridY, int gridZ, boolean urgent) {
        int maxSectionY = properties.getHeightInSections() - 1;
        for (int sx = properties.sectionX(gridX - 2); sx <= properties.sectionX(gridX + 2); sx++) {
            for (int sz = properties.sectionZ(gridZ - 2); sz <= properties.sectionZ(gridZ + 2); sz++) {
                ChunkColumn column = columns.get(sx, sz);
                if (column == null || !column.hasData()) {
                    continue;
                }
                int minY = Math.max(0, properties.sectionY(gridY - 2));
                int maxY = Math.min(maxSectionY, properties.sectionY(gridY + 2));
                for (int sy = minY; sy <= maxY; sy++) {
                    markSectionDirty(column.getSection(sy), urgent);
                }
            }
        }
    }

    /**
     * Marks a section's mesh out of date. Sections that haven't been meshed yet are meshed when their column is
     * ready anyway, so only meshed ones join the dirty set.
     * */
    public void markSectionDirty(TerrainSection section, boolean urgent) {
        section.markDirty(urgent);
        if (section.isMeshed()) {
            dirtySections.add(section);
        }
    }

    /**
     * @return The meshed sections that are out of date. The streamer removes sections as it rebuilds them.
     * */
    public Set<TerrainSection> getDirtySections() {
        return dirtySections;
    }

    /**
     * Marks every section dirty and relights every column, e.g. after the iso level changes.
     * */
    public void reloadChunks() {
        if (lighting != null) {
            lighting.relightAll();
        }
        for (ChunkColumn column : columns.values()) {
            if (column.hasData()) {
                for (TerrainSection section : column.getSections()) {
                    markSectionDirty(section, false);
                }
            }
        }
    }

    // --- Coordinates and queries

    /**
     * @return The grid coordinate containing the world coordinate.
     * */
    public int toGrid(float worldCoordinate) {
        return (int) Math.floor(worldCoordinate / getCubeSize());
    }

    /**
     * @return The grid coordinate nearest to the world coordinate.
     * */
    public int toNearestGrid(float worldCoordinate) {
        return Math.round(worldCoordinate / getCubeSize());
    }

    /**
     * @return The column X containing a world X coordinate. Likewise for Z.
     * */
    public int toColumnX(float worldX) {
        return properties.sectionX(toGrid(worldX));
    }

    public int toColumnZ(float worldZ) {
        return properties.sectionZ(toGrid(worldZ));
    }

    /**
     * Intersects a ray with the rendered surface.
     *
     * @return The exact hit point, surface normal and material, or null if nothing is hit within the distance.
     * */
    public RaycastResult raycast(Vector3f origin, Vector3f direction, float distance) {
        MarchingCubesRaycaster.Hit hit = MarchingCubesRaycaster.raycast(this::getDensity, this::getSolidMaterial,
                getCubeSize(), getIsoLevel(), origin, direction, distance, raycastNormalMode);
        return hit == null ? null
                : new RaycastResult(hit.position(), hit.normal(), hit.cell(), hit.distance(), hit.material());
    }

    /**
     * Sets how raycast normals are computed; match the mesh builder's normal mode so they agree with the shading.
     * */
    public void setRaycastNormalMode(NormalMode raycastNormalMode) {
        this.raycastNormalMode = raycastNormalMode;
    }

    // --- Settings

    public WorldLighting getLighting() {
        return lighting;
    }

    /**
     * Sets the lighting that light changes go through, or null for none (every point stays at its generated light,
     * which is none). Set it before loading columns.
     * */
    public void setLighting(WorldLighting lighting) {
        this.lighting = lighting;
    }

    /**
     * @return The lighting rules columns are generated with, or null without lighting.
     * */
    public LightingRules getLightingRules() {
        return lighting == null ? null : lighting.getRules();
    }

    public ColumnGenerator getColumnGenerator() {
        return columnGenerator;
    }

    public Material getTerrainMaterial() {
        return terrainMaterial;
    }

    /**
     * Sets the material sections are drawn with. Applies to sections loaded afterwards.
     * */
    public void setTerrainMaterial(Material terrainMaterial) {
        this.terrainMaterial = terrainMaterial;
    }

    public int getDefaultMaterial() {
        return defaultMaterial;
    }

    /**
     * Sets the material used for solid points that have none.
     * */
    public void setDefaultMaterial(int defaultMaterial) {
        this.defaultMaterial = defaultMaterial;
    }

    public int getGeneratorVersion() {
        return generatorVersion;
    }

    /**
     * Sets the version of the generator new columns are generated with (see
     * {@link com.branwilliams.cubes.save.GeneratorSettings#version()}).
     * */
    public void setGeneratorVersion(int generatorVersion) {
        this.generatorVersion = generatorVersion;
    }

    public float getCubeSize() {
        return properties.getCubeSize();
    }

    public org.joml.Vector3i getSectionDimensions() {
        return properties.getSectionDimensions();
    }

    public float getIsoLevel() {
        return properties.getIsoLevel();
    }

    public void setIsoLevel(float isoLevel) {
        float previous = properties.getIsoLevel();
        properties.setIsoLevel(isoLevel);
        if (lighting != null) {
            lighting.setIsoLevel(isoLevel);
        }
        if (water != null && previous != isoLevel) {
            waterIsoPass(previous, isoLevel);
        }
    }

    /**
     * Tells the water about every point whose openness flipped with an iso change: points that turned solid push
     * their water out, as an edit would, and points that opened wake the water around them.
     * */
    private void waterIsoPass(float previous, float current) {
        int sizeX = properties.getSectionDimensions().x;
        int sizeY = properties.getSectionDimensions().y;
        int sizeZ = properties.getSectionDimensions().z;
        for (ChunkColumn column : columns.values()) {
            if (!column.hasData()) {
                continue;
            }
            int originX = column.getPos().x() * sizeX, originZ = column.getPos().z() * sizeZ;
            TerrainSection[] sections = column.getSections();
            for (int s = 0; s < sections.length; s++) {
                TerrainChunkData data = sections[s].getData();
                for (int x = 0; x < sizeX; x++) {
                    for (int y = 0; y < sizeY; y++) {
                        for (int z = 0; z < sizeZ; z++) {
                            float density = data.getDensity(x, y, z);
                            boolean wasOpen = density < previous, open = density < current;
                            if (wasOpen == open) {
                                continue;
                            }
                            int gx = originX + x, gy = s * sizeY + y, gz = originZ + z;
                            if (!open && data.getWater(x, y, z) > 0) {
                                water.opacityChanged(gx, gy, gz, true);
                            } else if (open) {
                                water.wakeAround(gx, gy, gz);
                            }
                        }
                    }
                }
            }
        }
    }

    public WorldProperties getWorldProperties() {
        return properties;
    }
}
