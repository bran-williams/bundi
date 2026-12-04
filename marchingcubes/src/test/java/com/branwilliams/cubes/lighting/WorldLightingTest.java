package com.branwilliams.cubes.lighting;

import com.branwilliams.bundi.engine.util.PackedLight;
import com.branwilliams.cubes.terrain.TerrainBrush;
import com.branwilliams.cubes.terrain.TerrainMaterialRegistry;
import com.branwilliams.cubes.world.ChunkColumn;
import com.branwilliams.cubes.world.ColumnState;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import com.branwilliams.cubes.world.TestWorlds;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Light in a world of columns: lighting columns one by one and exchanging light across their borders gives the same
 * light as lighting the whole area at once, in any load order, and edits keep it that way.
 */
public class WorldLightingTest {

    private static final int SIZE = 16;

    private static final int HEIGHT_IN_SECTIONS = 2;

    /**
     * @return The light of the world's loaded area, lit from scratch as a single block.
     * */
    private static GridLightAccess litTogether(MarchingCubeWorld world, int minColumnX, int minColumnZ, int columnsX,
                                               int columnsZ) {
        int height = SIZE * HEIGHT_IN_SECTIONS;
        GridLightAccess grid = new GridLightAccess(columnsX * SIZE, height, columnsZ * SIZE, minColumnX * SIZE,
                minColumnZ * SIZE, true);
        LightingRules rules = TestWorlds.rules();
        for (int x = grid.originX; x < grid.originX + grid.sizeX; x++) {
            for (int z = grid.originZ; z < grid.originZ + grid.sizeZ; z++) {
                for (int y = 0; y < height; y++) {
                    boolean solid = world.isSolid(x, y, z);
                    grid.solid[grid.index(x, y, z)] = solid;
                    grid.emission[grid.index(x, y, z)] = solid ? rules.emission(world.getMaterial(x, y, z)) : 0;
                }
            }
        }
        grid.relightFromScratch();
        return grid;
    }

    private static void assertSameLight(GridLightAccess expected, MarchingCubeWorld world) {
        int mismatches = 0;
        String first = null;
        for (int x = expected.originX; x < expected.originX + expected.sizeX; x++) {
            for (int z = expected.originZ; z < expected.originZ + expected.sizeZ; z++) {
                for (int y = 0; y < expected.sizeY; y++) {
                    int want = expected.light[expected.index(x, y, z)];
                    int got = world.getLight(x, y, z);
                    if (want != got) {
                        mismatches++;
                        if (first == null) {
                            first = String.format("(%d, %d, %d): expected %04x, got %04x", x, y, z, want, got);
                        }
                    }
                }
            }
        }
        assertEquals(0, mismatches, "points with different light, first " + first);
    }

    @Test
    public void testTheTerrainHasCavesAndGlowingPoints() {
        // The other tests only mean something if light has walls to go around and emitters to come from.
        MarchingCubeWorld world = TestWorlds.world(SIZE, HEIGHT_IN_SECTIONS, 7, true);
        world.loadArea(0, 0, 1);
        int glowing = 0, darkAir = 0, partialSky = 0;
        for (int x = -SIZE; x < 2 * SIZE; x++) {
            for (int z = -SIZE; z < 2 * SIZE; z++) {
                for (int y = 0; y < SIZE * HEIGHT_IN_SECTIONS; y++) {
                    int light = world.getLight(x, y, z);
                    if (world.isSolid(x, y, z)) {
                        glowing += PackedLight.block(light) != 0 ? 1 : 0;
                    } else {
                        darkAir += PackedLight.sky(light) == 0 ? 1 : 0;
                        partialSky += PackedLight.sky(light) > 0 && PackedLight.sky(light) < 15 ? 1 : 0;
                    }
                }
            }
        }
        assertTrue(glowing > 20, "glowing points: " + glowing);
        assertTrue(darkAir > 50, "air without sky light (caves): " + darkAir);
        assertTrue(partialSky > 200, "air with some sky light (overhangs, cave mouths): " + partialSky);
    }

    @Test
    public void testBorderPassesMatchLightingTogether() {
        MarchingCubeWorld world = TestWorlds.world(SIZE, HEIGHT_IN_SECTIONS, 11, true);
        world.loadArea(0, 0, 1);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                assertEquals(ColumnState.LIT, world.getColumn(x, z).getState());
            }
        }
        assertSameLight(litTogether(world, -1, -1, 3, 3), world);
    }

    @Test
    public void testLoadOrderDoesNotChangeTheResult() {
        MarchingCubeWorld forward = TestWorlds.world(SIZE, HEIGHT_IN_SECTIONS, 3, true);
        MarchingCubeWorld backward = TestWorlds.world(SIZE, HEIGHT_IN_SECTIONS, 3, true);
        loadInOrder(forward, new int[][] {{0, 0}, {1, 0}, {0, 1}, {1, 1}});
        loadInOrder(backward, new int[][] {{1, 1}, {0, 1}, {1, 0}, {0, 0}});
        for (int x = 0; x < 2 * SIZE; x++) {
            for (int z = 0; z < 2 * SIZE; z++) {
                for (int y = 0; y < SIZE * HEIGHT_IN_SECTIONS; y++) {
                    assertEquals(forward.getLight(x, y, z), backward.getLight(x, y, z), x + "," + y + "," + z);
                }
            }
        }
        assertSameLight(litTogether(forward, 0, 0, 2, 2), forward);
    }

    /**
     * Loads and lights columns one at a time: each column's border pass runs as soon as it is loaded.
     * */
    private static void loadInOrder(MarchingCubeWorld world, int[][] order) {
        for (int[] pos : order) {
            ChunkColumn column = world.loadColumn(pos[0], pos[1]);
            world.getLighting().requestLit(column);
            world.getLighting().runToCompletion();
        }
    }

    @Test
    public void testEditsMatchRelightingFromScratch() {
        MarchingCubeWorld world = TestWorlds.world(SIZE, HEIGHT_IN_SECTIONS, 5, true);
        world.loadArea(0, 0, 1);
        TerrainMaterialRegistry registry = TerrainMaterialRegistry.fromJson(
                "[{\"id\": 1, \"name\": \"ground\", \"top\": {\"albedo\": \"g.png\"}},"
                        + " {\"id\": 3, \"name\": \"glow\", \"top\": {\"albedo\": \"c.png\"}, \"light\": [12, 6, 2]}]");

        // Dig a tunnel down from the surface across a column border, then build a glowing lump, then fill part of
        // the tunnel back in, running the engine with a tight budget in between, as frames would.
        for (int step = 0; step < 30; step++) {
            Vector3f center = new Vector3f(10F + step, 22F - step * 0.4F, 8F);
            TerrainBrush.sculpt(world, registry, center, 2.5F, false, 0.8F, TestWorlds.GROUND);
            world.getLighting().update();
        }
        for (int step = 0; step < 8; step++) {
            TerrainBrush.sculpt(world, registry, new Vector3f(-4F, 16F, -4F), 2F, true, 0.6F, TestWorlds.GLOW);
            world.getLighting().update();
        }
        TerrainBrush.paint(world, new Vector3f(20F, 12F, 8F), 3F, TestWorlds.GLOW);
        for (int step = 0; step < 10; step++) {
            TerrainBrush.sculpt(world, registry, new Vector3f(18F, 19F, 8F), 2F, true, 0.7F, TestWorlds.GROUND);
            world.getLighting().update();
        }
        world.getLighting().runToCompletion();

        assertSameLight(litTogether(world, -1, -1, 3, 3), world);
    }

    @Test
    public void testChangingTheIsoLevelRelightsEverything() {
        MarchingCubeWorld world = TestWorlds.world(SIZE, HEIGHT_IN_SECTIONS, 9, true);
        world.loadArea(0, 0, 1);
        world.setIsoLevel(0.3F);
        world.reloadChunks();
        world.getLighting().runToCompletion();

        GridLightAccess expected = litTogether(world, -1, -1, 3, 3);
        assertSameLight(expected, world);
    }
}
