package com.branwilliams.cubes.lighting;

import com.branwilliams.bundi.engine.util.PackedLight;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.world.ChunkColumn;
import com.branwilliams.cubes.world.ColumnGenerator.GeneratedColumn;
import com.branwilliams.cubes.world.ColumnState;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import com.branwilliams.cubes.world.TerrainSection;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps a world's light up to date on the main thread (step A of the lighting plan's threading):
 * <ul>
 *     <li><b>Border pass</b> (GENERATED → LIT): once a column and its neighbors have data, light is exchanged across
 *     its four faces in both directions. The column becomes {@link ColumnState#LIT} when the engine has finished.</li>
 *     <li><b>Edits:</b> the world reports points that turn solid or empty, and solid points whose emission changes.
 *     Only crossings of the iso level matter, not every density change.</li>
 *     <li><b>Iso level changes</b> relight every loaded column.</li>
 * </ul>
 * The engine runs with a time budget per frame and carries its queues over. Light stops at the edge of the loaded
 * area; when a column loads, its border pass pulls light back in.
 */
public class WorldLighting {

    /** The default time the engine may run per frame. */
    public static final long DEFAULT_BUDGET_NANOS = 2_000_000L;

    private final MarchingCubeWorld world;

    private final LightEngine engine;

    /** Columns whose border pass is queued; they become LIT when the engine runs dry. */
    private final Set<ChunkColumn> pendingLit = new LinkedHashSet<>();

    private LightingRules rules;

    private long budgetNanos = DEFAULT_BUDGET_NANOS;

    public WorldLighting(MarchingCubeWorld world, LightingRules rules) {
        this.world = world;
        this.rules = rules.withIsoLevel(world.getIsoLevel());
        this.engine = new LightEngine(new WorldLightAccess());
    }

    public LightingRules getRules() {
        return rules;
    }

    public void setIsoLevel(float isoLevel) {
        rules = rules.withIsoLevel(isoLevel);
    }

    public LightEngine getEngine() {
        return engine;
    }

    // --- Edits

    /**
     * A point crossed the iso level.
     * */
    public void opacityChanged(int x, int y, int z, boolean solid) {
        if (solid) {
            engine.pointBecameOpaque(x, y, z);
        } else {
            engine.pointBecameTransparent(x, y, z);
        }
    }

    /**
     * A solid point's material changed to one with different emission.
     * */
    public void emissionChanged(int x, int y, int z) {
        engine.emissionChanged(x, y, z);
    }

    // --- Columns

    /**
     * Queues the column's border pass. It becomes {@link ColumnState#LIT} when the engine has finished, unless it
     * is removed first. All eight neighbors should have data.
     * */
    public void requestLit(ChunkColumn column) {
        borderPass(column);
        pendingLit.add(column);
    }

    /**
     * @return True if the column is waiting for its border pass to finish.
     * */
    public boolean isPendingLit(ChunkColumn column) {
        return pendingLit.contains(column);
    }

    /**
     * Queues light to cross the column's four faces in both directions, wherever one side can brighten the other.
     * */
    public void borderPass(ChunkColumn column) {
        if (column == null || !column.hasData()) {
            return;
        }
        int x = column.getPos().x(), z = column.getPos().z();
        exchangeFace(column, world.getColumn(x + 1, z), true);
        exchangeFace(world.getColumn(x - 1, z), column, true);
        exchangeFace(column, world.getColumn(x, z + 1), false);
        exchangeFace(world.getColumn(x, z - 1), column, false);
    }

    /**
     * Exchanges light across the face between two adjacent columns.
     *
     * @param low The column with the lower coordinate.
     * @param high The next column along X (alongX) or Z.
     * */
    private void exchangeFace(ChunkColumn low, ChunkColumn high, boolean alongX) {
        if (low == null || high == null || !low.hasData() || !high.hasData()) {
            return;
        }
        TerrainSection[] lowSections = low.getSections();
        TerrainSection[] highSections = high.getSections();
        int sizeX = world.getSectionDimensions().x;
        int sizeY = world.getSectionDimensions().y;
        int sizeZ = world.getSectionDimensions().z;
        int along = alongX ? sizeZ : sizeX;
        for (int s = 0; s < lowSections.length; s++) {
            TerrainChunkData a = lowSections[s].getData();
            TerrainChunkData b = highSections[s].getData();
            if (a.isUniformLight() && b.isUniformLight() && a.getLight(0, 0, 0) == b.getLight(0, 0, 0)) {
                // Equal light on both sides everywhere: nothing can cross.
                continue;
            }
            for (int y = 0; y < sizeY; y++) {
                for (int t = 0; t < along; t++) {
                    int ax = alongX ? sizeX - 1 : t, az = alongX ? t : sizeZ - 1;
                    int bx = alongX ? 0 : t, bz = alongX ? t : 0;
                    int lightA = a.getLight(ax, y, az);
                    int lightB = b.getLight(bx, y, bz);
                    int gridY = s * sizeY + y;
                    if (brightens(lightA, lightB) && rules.isTransparent(b.getDensity(bx, y, bz))) {
                        engine.enqueueAddition(low.getPos().x() * sizeX + ax, gridY, low.getPos().z() * sizeZ + az);
                    }
                    if (brightens(lightB, lightA) && rules.isTransparent(a.getDensity(ax, y, az))) {
                        engine.enqueueAddition(high.getPos().x() * sizeX + bx, gridY,
                                high.getPos().z() * sizeZ + bz);
                    }
                }
            }
        }
    }

    /**
     * @return True if some channel of the first light would raise the second when spread one step sideways.
     * */
    private static boolean brightens(int light, int neighbor) {
        for (int c = 0; c < PackedLight.CHANNELS; c++) {
            if (PackedLight.get(light, c) - 1 > PackedLight.get(neighbor, c)) {
                return true;
            }
        }
        return false;
    }

    public void columnRemoved(ChunkColumn column) {
        pendingLit.remove(column);
    }

    // --- Running

    /**
     * Runs the engine for up to the budget, then promotes waiting columns to LIT if it has finished.
     *
     * @return True if the engine has finished.
     * */
    public boolean update() {
        boolean done = engine.run(System.nanoTime() + budgetNanos);
        if (done) {
            promotePending();
        }
        return done;
    }

    public void runToCompletion() {
        engine.runToCompletion();
        promotePending();
    }

    private void promotePending() {
        for (ChunkColumn column : pendingLit) {
            if (column.getState() == ColumnState.GENERATED) {
                column.setState(ColumnState.LIT);
            }
        }
        pendingLit.clear();
    }

    /**
     * Relights every column with data from scratch (stage 1 in each, then every border pass), e.g. after the iso
     * level changes. Runs stage 1 on this thread, so it stalls for a moment.
     * */
    public void relightAll() {
        engine.clear();
        List<ChunkColumn> columns = new ArrayList<>();
        for (ChunkColumn column : world.getColumns()) {
            if (column.hasData()) {
                columns.add(column);
            }
        }
        for (ChunkColumn column : columns) {
            TerrainSection[] sections = column.getSections();
            TerrainChunkData[] data = new TerrainChunkData[sections.length];
            for (int s = 0; s < sections.length; s++) {
                data[s] = sections[s].getData();
            }
            short[] heightmap = ColumnLighter.heightmap(data, rules.getIsoLevel());
            System.arraycopy(heightmap, 0, column.getHeightmap(), 0, heightmap.length);
            ColumnLighter.light(data, column.getHeightmap(), column.getPos().x() * world.getSectionDimensions().x,
                    column.getPos().z() * world.getSectionDimensions().z, rules);
        }
        for (ChunkColumn column : columns) {
            if (column.getState().isAtLeast(ColumnState.LIT) || pendingLit.contains(column)) {
                borderPass(column);
            }
        }
    }

    /**
     * Lights a generated column again with other rules, before it is published.
     * */
    public static void relightColumn(GeneratedColumn column, LightingRules rules) {
        short[] heightmap = ColumnLighter.heightmap(column.sections(), rules.getIsoLevel());
        System.arraycopy(heightmap, 0, column.heightmap(), 0, heightmap.length);
        int originX = column.pos().x() * column.sections()[0].getSizeX();
        int originZ = column.pos().z() * column.sections()[0].getSizeZ();
        ColumnLighter.light(column.sections(), column.heightmap(), originX, originZ, rules);
    }

    public long getBudgetNanos() {
        return budgetNanos;
    }

    public void setBudgetNanos(long budgetNanos) {
        this.budgetNanos = budgetNanos;
    }

    /**
     * @return The number of light nodes queued.
     * */
    public int getQueuedNodes() {
        return engine.queuedNodes();
    }

    public int getPendingLitCount() {
        return pendingLit.size();
    }

    @Override
    public String toString() {
        return "WorldLighting{queued=" + engine.queuedNodes() + ", pendingLit=" + pendingLit.size() + ", isoLevel="
                + rules.getIsoLevel() + '}';
    }

    /**
     * Reads and writes the world. Light changes mark the meshes that read them dirty.
     * */
    private final class WorldLightAccess implements LightAccess {

        @Override
        public int getLight(int x, int y, int z) {
            return world.getLight(x, y, z);
        }

        @Override
        public void setLight(int x, int y, int z, int packedLight) {
            world.setLight(x, y, z, packedLight);
        }

        @Override
        public boolean isTransparent(int x, int y, int z) {
            if (y >= world.getWorldProperties().getWorldHeight()) {
                return true;
            }
            return rules.isTransparent(world.getDensity(x, y, z));
        }

        @Override
        public int getEmission(int x, int y, int z) {
            if (isTransparent(x, y, z)) {
                return 0;
            }
            return rules.emission(world.getMaterial(x, y, z));
        }
    }
}
