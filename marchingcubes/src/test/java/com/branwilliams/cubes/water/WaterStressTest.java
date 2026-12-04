package com.branwilliams.cubes.water;

import com.branwilliams.cubes.save.ColumnCodec;
import com.branwilliams.cubes.save.MaterialMapping;
import com.branwilliams.cubes.save.SaveFormat;
import com.branwilliams.cubes.save.StoredColumn;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.world.ChunkColumn;
import com.branwilliams.cubes.world.ColumnPos;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import com.branwilliams.cubes.world.TestWorlds;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Seeded random edits between ticks: pouring, draining, sculpting, iso changes, and columns unloaded through the save
 * format and loaded again. After every tick the water's books balance exactly, and no ground holds water.
 */
public class WaterStressTest {

    private static final int SIZE = 16;

    private static final int HEIGHT = 2 * SIZE;

    /** The loaded area: columns -1 to 1 on both axes. */
    private static final int MIN = -SIZE, MAX = 2 * SIZE;

    /** A world under test, and the columns it has unloaded (as their saved bytes). */
    private static final class Run {

        final MarchingCubeWorld world;

        final WaterSimulation simulation;

        final Map<ColumnPos, byte[]> unloaded = new LinkedHashMap<>();

        final long initial;

        Run(long seed) {
            world = TestWorlds.world(SIZE, 2, seed, false);
            world.getColumnGenerator().setSeaLevel(18);
            simulation = new WaterSimulation(new WorldWaterAccess(world));
            world.setWater(simulation);
            world.loadArea(0, 0, 1);
            initial = total();
        }

        long loadedTotal() {
            long total = 0;
            for (int x = MIN; x < MAX; x++) {
                for (int z = MIN; z < MAX; z++) {
                    for (int y = 0; y < HEIGHT; y++) {
                        total += Math.max(0, world.getWater(x, y, z));
                    }
                }
            }
            return total;
        }

        long total() {
            long total = loadedTotal();
            for (Map.Entry<ColumnPos, byte[]> entry : unloaded.entrySet()) {
                for (TerrainChunkData data : decode(entry.getKey(), entry.getValue()).sections()) {
                    for (int i = 0; i < data.volume(); i++) {
                        total += data.getWaterAt(i);
                    }
                }
            }
            return total;
        }

        long expected() {
            return initial + simulation.getPoured() - simulation.getDrained() - simulation.getLost();
        }

        /** One random operation. */
        void step(Random random) {
            int op = random.nextInt(20);
            int x = MIN + random.nextInt(MAX - MIN), y = random.nextInt(HEIGHT), z = MIN + random.nextInt(MAX - MIN);
            if (op < 6) {
                for (int i = 0; i < 4; i++) {
                    simulation.pour(x + random.nextInt(3), y, z + random.nextInt(3), 1 + random.nextInt(WATER_FULL));
                }
            } else if (op < 9) {
                for (int i = 0; i < 4; i++) {
                    simulation.drain(x + random.nextInt(3), y, z + random.nextInt(3), 1 + random.nextInt(WATER_FULL));
                }
            } else if (op < 14) {
                // Raise or lower the ground in a small block.
                float change = (op < 12 ? 1F : -1F) * (0.5F + random.nextFloat() * 1.5F);
                for (int dx = 0; dx < 2; dx++) {
                    for (int dy = 0; dy < 2; dy++) {
                        for (int dz = 0; dz < 2; dz++) {
                            if (world.isInside(x + dx, y + dy, z + dz)) {
                                world.setDensity(x + dx, y + dy, z + dz,
                                        world.getDensity(x + dx, y + dy, z + dz) + change);
                            }
                        }
                    }
                }
            } else if (op < 15) {
                float iso = world.getIsoLevel() + (random.nextBoolean() ? 0.05F : -0.05F);
                world.setIsoLevel(Math.max(-0.2F, Math.min(0.2F, iso)));
            } else if (op < 17) {
                unloadOne(random);
            } else if (op < 19) {
                reloadOne();
            }
            // op 19: nothing, just ticks.
        }

        void unloadOne(Random random) {
            List<ColumnPos> candidates = new ArrayList<>();
            for (int cx = -1; cx <= 1; cx++) {
                for (int cz = -1; cz <= 1; cz++) {
                    ChunkColumn column = world.getColumn(cx, cz);
                    if ((cx != 0 || cz != 0) && column != null && column.hasData()) {
                        candidates.add(column.getPos());
                    }
                }
            }
            if (candidates.isEmpty()) {
                return;
            }
            ColumnPos pos = candidates.get(random.nextInt(candidates.size()));
            ChunkColumn column = world.getColumn(pos);
            TerrainChunkData[] sections = new TerrainChunkData[column.getSections().length];
            for (int s = 0; s < sections.length; s++) {
                sections[s] = column.getSection(s).getData();
            }
            byte[] payload;
            try {
                payload = ColumnCodec.encode(new StoredColumn(pos, sections, 0, false), MaterialMapping.identity(),
                        SaveFormat.COMPRESSION_DEFLATE);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            world.removeColumn(pos);
            unloaded.put(pos, payload);
        }

        void reloadOne() {
            if (unloaded.isEmpty()) {
                return;
            }
            ColumnPos pos = unloaded.keySet().iterator().next();
            StoredColumn stored = decode(pos, unloaded.remove(pos));
            world.insertColumn(world.getColumnGenerator().prepareLoaded(stored, null, world.getIsoLevel()));
        }

        /** Every unloaded column back, so two runs can be compared point for point. */
        void reloadAll() {
            while (!unloaded.isEmpty()) {
                reloadOne();
            }
        }

        void checkGround() {
            for (int x = MIN; x < MAX; x++) {
                for (int z = MIN; z < MAX; z++) {
                    for (int y = 0; y < HEIGHT; y++) {
                        int water = world.getWater(x, y, z);
                        if (water > 0) {
                            assertTrue(world.isWaterOpen(x, y, z), "ground holds water at " + x + "," + y + "," + z);
                            assertTrue(water <= simulation.restAmount(x, y, z) + 2 * WATER_FULL,
                                    "far past its rest amount at " + x + "," + y + "," + z + ": " + water);
                        }
                    }
                }
            }
        }
    }

    private static StoredColumn decode(ColumnPos pos, byte[] payload) {
        try {
            return ColumnCodec.decode(payload, pos, 2, SIZE, MaterialMapping.identity());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void play(Run run, long seed, int steps, boolean check) {
        Random random = new Random(seed);
        for (int i = 0; i < steps; i++) {
            run.step(random);
            int ticks = 1 + random.nextInt(3);
            for (int t = 0; t < ticks; t++) {
                run.simulation.tick();
                if (check) {
                    assertEquals(run.expected(), run.total(), "the books balance after step " + i);
                }
            }
            if (check && i % 25 == 0) {
                run.checkGround();
            }
        }
    }

    @Test
    public void testTheBooksBalanceUnderRandomEdits() {
        for (long seed = 1; seed <= 3; seed++) {
            Run run = new Run(seed * 31);
            play(run, seed, 400, true);
            run.checkGround();
            assertEquals(0, run.simulation.getOverflow(), "nothing reached the storage limit");
            assertTrue(run.simulation.getPoured() > 0 && run.simulation.getDrained() > 0);
        }
    }

    @Test
    public void testUnloadingAColumnMidTickKeepsTheBooks() {
        Run run = new Run(13);
        // Water poured on the sea in column 0, right up to column 1: it spreads across the border.
        for (int x = 8; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                run.simulation.pour(x, 18, z, WATER_FULL);
            }
        }
        run.simulation.tick();
        assertTrue(run.simulation.getActiveCount() > 300, "plenty of moving water");
        // A frame whose budget ran out halfway through the tick.
        run.simulation.tickPartly(run.simulation.getActiveCount());
        assertFalse(run.simulation.isSettled(), "the tick is still in progress");
        ChunkColumn column = run.world.getColumn(1, 0);
        TerrainChunkData[] sections = new TerrainChunkData[column.getSections().length];
        for (int s = 0; s < sections.length; s++) {
            sections[s] = column.getSection(s).getData();
        }
        run.world.removeColumn(column.getPos());
        try {
            run.unloaded.put(column.getPos(), ColumnCodec.encode(new StoredColumn(column.getPos(), sections, 0, false),
                    MaterialMapping.identity(), SaveFormat.COMPRESSION_DEFLATE));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        assertEquals(run.expected(), run.total(), "the tick finished before the column left");
        run.simulation.runUntilSettled(2_000);
        assertEquals(run.expected(), run.total());
    }

    @Test
    public void testTheSameEditsGiveTheSameWater() {
        Run first = new Run(77), second = new Run(77);
        play(first, 5, 250, false);
        play(second, 5, 250, false);
        first.reloadAll();
        second.reloadAll();
        for (int x = MIN; x < MAX; x++) {
            for (int z = MIN; z < MAX; z++) {
                for (int y = 0; y < HEIGHT; y++) {
                    assertEquals(first.world.getWater(x, y, z), second.world.getWater(x, y, z),
                            "the same water at " + x + "," + y + "," + z);
                }
            }
        }
        assertEquals(first.simulation.getLost(), second.simulation.getLost());
    }
}
