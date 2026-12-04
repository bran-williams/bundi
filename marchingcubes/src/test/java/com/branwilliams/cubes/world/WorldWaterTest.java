package com.branwilliams.cubes.world;

import com.branwilliams.cubes.save.ColumnCodec;
import com.branwilliams.cubes.save.MaterialMapping;
import com.branwilliams.cubes.save.SaveFormat;
import com.branwilliams.cubes.save.StoredColumn;
import com.branwilliams.cubes.terrain.LayeredMaterialRule;
import com.branwilliams.cubes.terrain.NoiseTerrainGenerator;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.water.WaterMeshData;
import com.branwilliams.cubes.water.WaterMesher;
import com.branwilliams.cubes.water.WaterSimulation;
import com.branwilliams.cubes.water.WorldWaterAccess;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Water in a world of columns: the generated sea, edits, streaming borders, meshing and saving.
 */
public class WorldWaterTest {

    private static final int SIZE = 16;

    /** Flat ground: solid below y = 9.5. */
    private static MarchingCubeWorld flatWorld(int seaLevel) {
        WorldProperties properties = new WorldProperties(2, new Vector3i(SIZE), 1F, 0F);
        MarchingCubeWorld world = new MarchingCubeWorld(properties, new NoiseTerrainGenerator(
                (x, y, z, iso) -> (9.5F - y) * 0.5F, 0F, new LayeredMaterialRule().layer(1, 2).bottom(2)));
        world.getColumnGenerator().setSeaLevel(seaLevel);
        WaterSimulation simulation = new WaterSimulation(new WorldWaterAccess(world));
        world.setWater(simulation);
        return world;
    }

    private static long totalWater(MarchingCubeWorld world, int minColumn, int maxColumn) {
        long total = 0;
        for (int x = minColumn * SIZE; x < (maxColumn + 1) * SIZE; x++) {
            for (int z = minColumn * SIZE; z < (maxColumn + 1) * SIZE; z++) {
                for (int y = 0; y < 2 * SIZE; y++) {
                    total += Math.max(0, world.getWater(x, y, z));
                }
            }
        }
        return total;
    }

    @Test
    public void testTheSeaFillsPitsAndTheCavesItReachesAtRest() {
        MarchingCubeWorld world = TestWorlds.world(SIZE, 2, 31, false);
        world.getColumnGenerator().setSeaLevel(24);
        WaterSimulation simulation = new WaterSimulation(new WorldWaterAccess(world));
        world.setWater(simulation);
        world.loadArea(0, 0, 1);
        int wet = 0, flooded = 0, sealedDry = 0;
        for (int x = -SIZE; x < 2 * SIZE; x++) {
            for (int z = -SIZE; z < 2 * SIZE; z++) {
                boolean belowGround = false;
                for (int y = 23; y >= 0; y--) {
                    boolean open = world.isWaterOpen(x, y, z);
                    int water = world.getWater(x, y, z);
                    int rest = WATER_FULL + (23 - y) * WaterSimulation.COMPRESSION;
                    if (!open) {
                        belowGround = true;
                        assertEquals(0, water, "no water in solid points");
                    } else if (!belowGround) {
                        assertEquals(rest, water, "the sea at " + x + "," + y + "," + z);
                        wet++;
                    } else if (water > 0) {
                        assertEquals(rest, water, "a flooded cave is at rest at " + x + "," + y + "," + z);
                        flooded++;
                    } else {
                        sealedDry++;
                    }
                }
            }
        }
        assertTrue(wet > 1000 && flooded > 50 && sealedDry > 50, "the terrain has all three: " + wet + " sea, "
                + flooded + " flooded cave, " + sealedDry + " dry cave");
        // Only caves that reach the sea through a neighboring column are left to flood.
        assertTrue(simulation.getActiveCount() < (wet + flooded) / 20, "loading wakes little: "
                + simulation.getActiveCount() + " of " + (wet + flooded));
        System.out.printf("sea %d, flooded caves %d, dry caves %d, woken %d%n", wet, flooded, sealedDry,
                simulation.getActiveCount());
    }

    @Test
    public void testWaterPouredOnCavesSettles() {
        // Rough terrain with caves: the water falls, finds its way down, spreads and stops. Small flows that
        // overshoot would keep it moving forever instead.
        MarchingCubeWorld world = TestWorlds.world(SIZE, 2, 31, false);
        WaterSimulation simulation = new WaterSimulation(new WorldWaterAccess(world));
        world.setWater(simulation);
        world.loadArea(0, 0, 2);
        for (int x = 4; x < 12; x++) {
            for (int z = 4; z < 12; z++) {
                for (int y = 20; y < 30; y++) {
                    simulation.pour(x, y, z, WATER_FULL);
                }
            }
        }
        long before = totalWater(world, -2, 2);
        assertTrue(before > 100L * WATER_FULL, "poured: " + before / WATER_FULL);
        int ticks = simulation.runUntilSettled(20_000);
        assertTrue(simulation.isSettled(), "the water comes to rest (" + simulation.getActiveCount() + " active)");
        assertTrue(ticks > 10, "it had to flow first: " + ticks);
        assertEquals(before, totalWater(world, -2, 2) + simulation.getLost(), "none appeared or vanished");
        assertTrue(simulation.getLost() < before / 50, "little dried: " + simulation.getLost());
    }

    @Test
    public void testOnlyFallingWaterSplashes() {
        MarchingCubeWorld world = flatWorld(14);
        world.loadArea(0, 0, 1);
        WaterSimulation simulation = world.getWater();
        // A sea with compressed water woken all through it: it settles without a single splash.
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                for (int y = 10; y < 14; y++) {
                    simulation.pour(x, y, z, 1);
                }
            }
        }
        int splashes = 0;
        for (int tick = 0; tick < 1000 && !simulation.isSettled(); tick++) {
            simulation.tick();
            splashes += simulation.getSplashCount();
        }
        assertEquals(0, splashes, "settling water doesn't splash");

        // A stream poured from high above lands on the surface: the sea's top layer (y = 13), or the mound the poured
        // water builds on it. Never in the air.
        int landed = 0;
        for (int tick = 0; tick < 60; tick++) {
            simulation.pour(8, 28, 8, WATER_FULL);
            simulation.tick();
            for (int i = 0; i < simulation.getSplashCount(); i++) {
                int y = com.branwilliams.cubes.world.GridKey.y(simulation.getSplashKey(i));
                assertTrue(y >= 13 && y <= 15, "it lands on the surface, not at y = " + y);
                landed++;
            }
        }
        assertTrue(landed > 10, "the stream splashes: " + landed);
    }

    @Test
    public void testAGeneratedSeaIsAtRest() {
        MarchingCubeWorld world = flatWorld(14);
        world.loadArea(0, 0, 1);
        WaterSimulation simulation = world.getWater();
        assertEquals(0, simulation.getActiveCount(), "nothing to wake: the sea is calm and the edges are walls");
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                for (int y = 10; y < 14; y++) {
                    simulation.wake(x, y, z);
                }
            }
        }
        long before = totalWater(world, -1, 1);
        simulation.tick();
        assertTrue(simulation.isSettled(), "woken, it finds nothing to do");
        assertEquals(before, totalWater(world, -1, 1));
    }

    @Test
    public void testRaisingTerrainUnderWaterKeepsTheWater() {
        MarchingCubeWorld world = flatWorld(14);
        world.loadArea(0, 0, 1);
        WaterSimulation simulation = world.getWater();
        long before = totalWater(world, -1, 1);
        for (int x = 4; x < 9; x++) {
            for (int z = 4; z < 9; z++) {
                for (int y = 10; y < 13; y++) {
                    world.setDensity(x, y, z, 2F);
                }
            }
        }
        assertEquals(before, totalWater(world, -1, 1), "pushed aside, not lost");
        simulation.runUntilSettled(20_000);
        assertEquals(before, totalWater(world, -1, 1) + simulation.getLost(), "the total holds while it settles");
        assertEquals(0, world.getWater(6, 11, 6), "nothing inside the raised ground");
    }

    @Test
    public void testRaisingTerrainAgainAndAgainUnderDeepWaterKeepsTheBooks() {
        MarchingCubeWorld world = flatWorld(30);
        world.loadArea(0, 0, 1);
        WaterSimulation simulation = world.getWater();
        long before = totalWater(world, -1, 1);
        // Push a pillar up through 20 cells of water, one layer at a time, ticking a little between layers.
        for (int y = 10; y < 30; y++) {
            for (int x = 6; x < 10; x++) {
                for (int z = 6; z < 10; z++) {
                    world.setDensity(x, y, z, 2F);
                }
            }
            simulation.tick();
        }
        assertEquals(before, totalWater(world, -1, 1) + simulation.getLost(), "every unit is in the water or counted");
        assertEquals(0, simulation.getOverflow(), "nothing reached the storage limit");
        simulation.runUntilSettled(20_000);
        assertEquals(before, totalWater(world, -1, 1) + simulation.getLost());
        assertEquals(0, world.getWater(7, 20, 7), "nothing inside the pillar");
    }

    @Test
    public void testChangingTheIsoLevelMovesWaterOutOfTheGround() {
        MarchingCubeWorld world = flatWorld(14);
        world.loadArea(0, 0, 1);
        WaterSimulation simulation = world.getWater();
        long before = totalWater(world, -1, 1);
        // The ground is (9.5 - y) / 2: at iso -0.4, the points at y = 10 become ground.
        world.setIsoLevel(-0.4F);
        for (int x = -SIZE; x < 2 * SIZE; x++) {
            for (int z = -SIZE; z < 2 * SIZE; z++) {
                assertFalse(world.isWaterOpen(x, 10, z));
                assertEquals(0, world.getWater(x, 10, z), "no water in the new ground at " + x + "," + z);
            }
        }
        assertEquals(before, totalWater(world, -1, 1) + simulation.getLost(), "pushed up, not lost");
        simulation.runUntilSettled(20_000);
        assertEquals(before, totalWater(world, -1, 1) + simulation.getLost());
        assertTrue(simulation.getLost() < before / 100, "almost none sealed: " + simulation.getLost());
    }

    @Test
    public void testWaterStopsAtAnUnloadedColumnAndFlowsInOnceItLoads() {
        MarchingCubeWorld world = flatWorld(ColumnGenerator.NO_SEA);
        world.loadColumn(0, 0);
        WaterSimulation simulation = world.getWater();
        for (int z = 0; z < SIZE; z++) {
            for (int y = 10; y < 14; y++) {
                simulation.pour(15, y, z, WATER_FULL);
            }
        }
        simulation.runUntilSettled(20_000);
        long before = totalWater(world, -1, 1);
        assertEquals(WaterAccess(world, 16, 10, 5), -1, "the neighbor isn't loaded");

        world.loadColumn(1, 0);
        assertTrue(simulation.getActiveCount() > 0, "the border woke up");
        simulation.runUntilSettled(20_000);
        assertTrue(world.getWater(20, 10, 5) > 0, "water ran into the new column");
        assertEquals(before, totalWater(world, -1, 1) + simulation.getLost(), "and none appeared or vanished");
    }

    private static int WaterAccess(MarchingCubeWorld world, int x, int y, int z) {
        return world.getWater(x, y, z);
    }

    @Test
    public void testStillWaterMeshesFlatAtItsLevelAndSectionsMeet() {
        MarchingCubeWorld world = flatWorld(14);
        world.loadArea(0, 0, 1);
        WaterMesher mesher = new WaterMesher();
        WaterMeshData left = mesher.build(SectionField.capture(world, world.getSection(0, 0, 0)));
        WaterMeshData right = mesher.build(SectionField.capture(world, world.getSection(1, 0, 0)));
        assertFalse(left.isEmpty());

        int tops = 0;
        for (int v = 0; v < left.vertexCount(); v++) {
            if (left.normals()[v * 3 + 1] > 0.9F) {
                assertEquals(13.5F, left.positions()[v * 3 + 1], 1e-4F, "the surface sits at sea level - 0.5");
                tops++;
            }
        }
        assertTrue(tops > 100);

        // Vertices on the shared face (x = 16 in the left section, x = 0 in the right one) match.
        Map<String, Float> leftBorder = border(left, SIZE);
        Map<String, Float> rightBorder = border(right, 0);
        assertFalse(leftBorder.isEmpty());
        assertEquals(leftBorder, rightBorder);
    }

    private static Map<String, Float> border(WaterMeshData mesh, float plane) {
        Map<String, Float> vertices = new HashMap<>();
        for (int v = 0; v < mesh.vertexCount(); v++) {
            if (mesh.positions()[v * 3] == plane) {
                vertices.put(mesh.positions()[v * 3 + 1] + "," + mesh.positions()[v * 3 + 2],
                        mesh.normals()[v * 3 + 1]);
            }
        }
        return vertices;
    }

    @Test
    public void testASpringFillsABasinAndKeepsItFull() throws Exception {
        MarchingCubeWorld world = flatWorld(ColumnGenerator.NO_SEA);
        world.loadArea(0, 0, 1);
        WaterSimulation simulation = world.getWater();
        // A basin: walls around x, z 4-8 from the ground (y = 10) up to y = 13.
        for (int x = 3; x <= 9; x++) {
            for (int z = 3; z <= 9; z++) {
                if (x == 3 || x == 9 || z == 3 || z == 9) {
                    for (int y = 10; y <= 13; y++) {
                        world.setDensity(x, y, z, 2F);
                    }
                }
            }
        }
        assertTrue(world.addSpring(6, 12, 6));
        assertFalse(world.addSpring(6, 12, 6), "already a spring");
        for (int tick = 0; tick < 400; tick++) {
            simulation.tick();
        }
        assertTrue(world.getWater(6, 12, 6) >= WATER_FULL - 2 * WaterSimulation.COMPRESSION, "the spring is full");
        assertTrue(world.getWater(5, 10, 5) >= WATER_FULL, "the basin filled");
        assertTrue(simulation.getPoured() > 20L * WATER_FULL, "the spring added water: " + simulation.getPoured());

        // Saved with its column, and back after reloading.
        ChunkColumn column = world.getColumn(0, 0);
        TerrainChunkData[] sections = {column.getSection(0).getData(), column.getSection(1).getData()};
        StoredColumn stored = new StoredColumn(column.getPos(), sections, 1, false);
        byte[] payload = ColumnCodec.encode(stored, MaterialMapping.identity(), SaveFormat.COMPRESSION_DEFLATE);
        world.removeColumn(column.getPos());
        assertFalse(simulation.isSpring(6, 12, 6), "gone with its column");
        StoredColumn read = ColumnCodec.decode(payload, column.getPos(), 2, SIZE, MaterialMapping.identity());
        world.insertColumn(world.getColumnGenerator().prepareLoaded(read, null, world.getIsoLevel()));
        assertTrue(simulation.isSpring(6, 12, 6), "back with its column");
        assertTrue(world.removeSpring(6, 12, 6));
        assertFalse(simulation.isSpring(6, 12, 6));
    }

    @Test
    public void testWaterIsSaved() throws Exception {
        MarchingCubeWorld world = flatWorld(14);
        ChunkColumn column = world.loadColumn(0, 0);
        TerrainChunkData[] sections = {column.getSection(0).getData(), column.getSection(1).getData()};
        sections[1].fillWater(1234);
        sections[0].setWater(3, 12, 3, 77);
        StoredColumn stored = new StoredColumn(column.getPos(), sections, 1, false);
        byte[] payload = ColumnCodec.encode(stored, MaterialMapping.identity(), SaveFormat.COMPRESSION_DEFLATE);
        StoredColumn read = ColumnCodec.decode(payload, column.getPos(), 2, SIZE, MaterialMapping.identity());
        for (int s = 0; s < 2; s++) {
            for (int i = 0; i < sections[s].volume(); i++) {
                assertEquals(sections[s].getWaterAt(i), read.sections()[s].getWaterAt(i), "section " + s + " " + i);
            }
        }
        assertTrue(read.sections()[1].isUniformWater(), "uniform water stays one value");
    }
}
