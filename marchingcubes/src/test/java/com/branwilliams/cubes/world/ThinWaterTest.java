package com.branwilliams.cubes.world;

import com.branwilliams.cubes.terrain.LayeredMaterialRule;
import com.branwilliams.cubes.terrain.NoiseTerrainGenerator;
import com.branwilliams.cubes.water.WaterMeshData;
import com.branwilliams.cubes.water.WaterMesher;
import com.branwilliams.cubes.water.WaterSimulation;
import com.branwilliams.cubes.water.WorldWaterAccess;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Thin water: a trickle down a slope stays a rivulet, and a puddle stops spreading.
 */
public class ThinWaterTest {

    /** Ground falling 0.8 cells per cell along x (about 40 degrees), from y = 28 at x = 0. */
    static MarchingCubeWorld slope() {
        MarchingCubeWorld world = new MarchingCubeWorld(new WorldProperties(2, new Vector3i(16), 1F, 0F),
                new NoiseTerrainGenerator((x, y, z, iso) -> (28F - 0.8F * x - y) * 0.5F, 0F,
                        new LayeredMaterialRule().layer(1, 2).bottom(2)));
        world.setWater(new WaterSimulation(new WorldWaterAccess(world)));
        world.loadArea(0, 0, 1);
        return world;
    }

    /** Pours a quarter cell a tick at the top of the slope, for a number of ticks. */
    static void trickle(MarchingCubeWorld world, int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            world.getWater().pour(2, 27, 8, WATER_FULL / 4);
            world.getWater().tick();
        }
    }

    @Test
    public void testATrickleStaysARivulet() {
        MarchingCubeWorld world = slope();
        trickle(world, 120);
        int wet = 0;
        long total = 0;
        for (int x = -16; x < 32; x++) {
            for (int z = -16; z < 32; z++) {
                for (int y = 0; y < 32; y++) {
                    int water = world.getWater(x, y, z);
                    if (water > 0) {
                        wet++;
                        total += water;
                    }
                }
            }
        }
        double average = total / (double) wet / WATER_FULL;
        // Its width down the slope, away from where it is poured (which overflows) and from the pool at the bottom
        // of the world (x > 30): how many z positions hold water
        // at each x it reaches.
        int widest = 0, reached = 0;
        for (int x = 8; x < 28; x++) {
            int width = 0;
            for (int z = -16; z < 32; z++) {
                for (int y = 0; y < 32; y++) {
                    if (world.getWater(x, y, z) > 0) {
                        width++;
                        break;
                    }
                }
            }
            widest = Math.max(widest, width);
            reached += width > 0 ? 1 : 0;
        }
        System.out.printf("trickle: %d wet points, %.2f cells each on average, %d wide at most%n", wet, average,
                widest);
        assertTrue(reached > 16, "it runs down the slope: " + reached + " of 20 rows");
        assertTrue(widest <= 5, "a narrow rivulet, not a film across the slope: " + widest + " wide");
        assertTrue(average > 0.1, "thicker than a film: " + average);
    }

    @Test
    public void testATrickleDrawsNoStubsAndChangesGently() {
        MarchingCubeWorld world = slope();
        trickle(world, 160);
        WaterMesher mesher = new WaterMesher();
        int previous = -1;
        double worstChange = 0;
        for (int tick = 0; tick < 20; tick++) {
            world.getWater().pour(2, 27, 8, WATER_FULL / 4);
            world.getWater().tick();
            WaterMeshData mesh = mesher.build(SectionField.capture(world, world.getSection(0, 1, 0)));
            for (int v = 0; v < mesh.vertexCount(); v++) {
                float x = mesh.positions()[v * 3], y = mesh.positions()[v * 3 + 1] + 16;
                if (x < 6F) {
                    // Where it is poured, the water piles up and overflows: that is a pool.
                    continue;
                }
                float ground = 28F - 0.8F * x;
                assertTrue(y <= ground + 0.75F, "no stream stubs standing off the slope: y " + y + " over ground "
                        + ground + " at x " + x);
            }
            if (previous > 0) {
                worstChange = Math.max(worstChange, Math.abs(mesh.triangleCount() - previous) / (double) previous);
            }
            previous = mesh.triangleCount();
        }
        System.out.printf("trickle mesh: %d triangles, worst change %.1f%% a tick%n", previous, worstChange * 100);
        assertTrue(worstChange < 0.05, "a steady trickle's mesh changes gently: " + worstChange);
    }

    @Test
    public void testATrickleIsDrawnAsWaterLyingOnItsSlope() {
        MarchingCubeWorld world = slope();
        trickle(world, 160);
        // The slope crosses four sections: x 0-15 and 16-31, y 0-15 and 16-31.
        boolean[] covered = new boolean[32];
        for (int sx = 0; sx <= 1; sx++) {
            for (int sy = 0; sy <= 1; sy++) {
                WaterMeshData mesh = new WaterMesher().build(SectionField.capture(world, world.getSection(sx, sy, 0)));
                for (int v = 0; v < mesh.vertexCount(); v++) {
                    if (mesh.streams()[v * 4 + 3] < 0.5F) {
                        continue;
                    }
                    float x = mesh.positions()[v * 3] + sx * 16, y = mesh.positions()[v * 3 + 1] + sy * 16;
                    float above = y - (28F - 0.8F * x);
                    // On the slope (not the pool at the bottom, x > 28): off the ground by its lift and depth (along
                    // the normal; a little more vertically).
                    assertTrue(x > 28F || (above > 0F && above < 0.85F), "the sheet lies on the slope: " + above
                            + " above it at x " + x);
                    if (mesh.streams()[v * 4 + 2] > 0.5F && x >= 0F && x < 32F) {
                        covered[(int) x] = true;
                    }
                }
            }
        }
        // Down the whole slope, from where it is poured (x = 2) to the pool at the bottom of the world.
        for (int x = 4; x < 28; x++) {
            assertTrue(covered[x], "the running water is drawn at x " + x);
        }
    }

    @Test
    public void testASettledPoolsMeshDoesNotChange() {
        MarchingCubeWorld world = WorldWaterTestWorlds.flat();
        WaterSimulation simulation = world.getWater();
        // A walled basin, x and z 4-11, filled about a cell deep.
        for (int x = 3; x <= 12; x++) {
            for (int z = 3; z <= 12; z++) {
                if (x == 3 || x == 12 || z == 3 || z == 12) {
                    for (int y = 10; y <= 13; y++) {
                        world.setDensity(x, y, z, 2F);
                    }
                }
            }
        }
        for (int x = 4; x < 12; x++) {
            for (int z = 4; z < 12; z++) {
                simulation.pour(x, 10, z, WATER_FULL);
            }
        }
        simulation.runUntilSettled(20_000);
        for (int tick = 0; tick < 40; tick++) {
            simulation.tick();
        }
        WaterMesher mesher = new WaterMesher();
        WaterMeshData first = mesher.build(SectionField.capture(world, world.getSection(0, 0, 0)));
        simulation.tick();
        WaterMeshData second = mesher.build(SectionField.capture(world, world.getSection(0, 0, 0)));
        assertFalse(first.isEmpty());
        assertArrayEquals(first.positions(), second.positions(), "nothing moves");
    }

    @Test
    public void testAPuddleStopsSpreading() {
        MarchingCubeWorld world = WorldWaterTestWorlds.flat();
        WaterSimulation simulation = world.getWater();
        // Two cells of water on flat ground: it spreads to about an eighth of a cell deep and stops.
        simulation.pour(8, 10, 8, WATER_FULL);
        simulation.pour(8, 10, 9, WATER_FULL);
        simulation.runUntilSettled(20_000);
        assertTrue(simulation.isSettled());
        int wet = 0;
        for (int x = -16; x < 32; x++) {
            for (int z = -16; z < 32; z++) {
                if (world.getWater(x, 10, z) > 0) {
                    wet++;
                }
            }
        }
        assertTrue(wet >= 8 && wet <= 24, "about 2 / (1/8) = 16 points: " + wet);
        assertEquals(2L * WATER_FULL, totalAt(world, 10) + simulation.getLost());
    }

    private static long totalAt(MarchingCubeWorld world, int y) {
        long total = 0;
        for (int x = -16; x < 32; x++) {
            for (int z = -16; z < 32; z++) {
                total += Math.max(0, world.getWater(x, y, z));
            }
        }
        return total;
    }

    /** A flat world: ground below y = 9.5, no sea. */
    static final class WorldWaterTestWorlds {
        static MarchingCubeWorld flat() {
            MarchingCubeWorld world = new MarchingCubeWorld(new WorldProperties(2, new Vector3i(16), 1F, 0F),
                    new NoiseTerrainGenerator((x, y, z, iso) -> (9.5F - y) * 0.5F, 0F,
                            new LayeredMaterialRule().layer(1, 2).bottom(2)));
            world.setWater(new WaterSimulation(new WorldWaterAccess(world)));
            world.loadArea(0, 0, 1);
            return world;
        }
    }
}
