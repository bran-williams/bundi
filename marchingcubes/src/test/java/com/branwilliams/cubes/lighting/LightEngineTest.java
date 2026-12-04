package com.branwilliams.cubes.lighting;

import com.branwilliams.bundi.engine.util.PackedLight;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static com.branwilliams.bundi.engine.util.PackedLight.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Flood fill rules on synthetic grids, and the key test for removal: any sequence of edits applied incrementally
 * ends with the same light as relighting from scratch.
 */
public class LightEngineTest {

    private static int manhattan(int x, int y, int z, int cx, int cy, int cz) {
        return Math.abs(x - cx) + Math.abs(y - cy) + Math.abs(z - cz);
    }

    /** An empty box, closed above, with one solid emitter at its center. */
    private static GridLightAccess boxWithEmitter(int size, int emission) {
        GridLightAccess grid = new GridLightAccess(size, size, size, false);
        int c = size / 2;
        grid.solid[grid.index(c, c, c)] = true;
        grid.emission[grid.index(c, c, c)] = emission;
        return grid;
    }

    @Test
    public void testASingleEmitterMakesADiamondFalling14To1() {
        GridLightAccess grid = boxWithEmitter(33, pack(0, 15, 0, 0));
        LightEngine engine = new LightEngine(grid);
        engine.emissionChanged(16, 16, 16);
        engine.runToCompletion();

        assertEquals(15, grid.level(16, 16, 16, RED), "the emitter keeps its own light");
        for (int x = 0; x < 33; x++) {
            for (int y = 0; y < 33; y++) {
                for (int z = 0; z < 33; z++) {
                    int distance = manhattan(x, y, z, 16, 16, 16);
                    if (distance == 0) {
                        continue;
                    }
                    assertEquals(Math.max(0, 15 - distance), grid.level(x, y, z, RED), x + "," + y + "," + z);
                    assertEquals(0, grid.level(x, y, z, GREEN));
                    assertEquals(0, grid.level(x, y, z, SKY));
                }
            }
        }
    }

    @Test
    public void testRemovingTheEmitterBringsEverythingBackToZero() {
        GridLightAccess grid = boxWithEmitter(33, pack(0, 15, 9, 3));
        LightEngine engine = new LightEngine(grid);
        engine.emissionChanged(16, 16, 16);
        engine.runToCompletion();
        assertEquals(14, grid.level(17, 16, 16, RED));

        grid.emission[grid.index(16, 16, 16)] = 0;
        engine.emissionChanged(16, 16, 16);
        engine.runToCompletion();
        for (int value : grid.light) {
            assertEquals(0, value);
        }
    }

    @Test
    public void testOverlappingLightsTakeThePerChannelMaximum() {
        GridLightAccess grid = new GridLightAccess(33, 9, 9, false);
        int[][] emitters = {{10, 4, 4}, {16, 4, 4}};
        LightEngine engine = new LightEngine(grid);
        for (int[] e : emitters) {
            grid.solid[grid.index(e[0], e[1], e[2])] = true;
            grid.emission[grid.index(e[0], e[1], e[2])] = pack(0, 15, 0, 0);
            engine.emissionChanged(e[0], e[1], e[2]);
        }
        engine.runToCompletion();

        for (int x = 0; x < 33; x++) {
            for (int y = 0; y < 9; y++) {
                for (int z = 0; z < 9; z++) {
                    if (grid.solid[grid.index(x, y, z)]) {
                        continue;
                    }
                    // Light goes around a solid emitter, so a path through the other one is two steps longer.
                    int expected = 0;
                    for (int[] e : emitters) {
                        int distance = manhattan(x, y, z, e[0], e[1], e[2]);
                        boolean blocked = y == 4 && z == 4 && ((x < 10 && e[0] == 16) || (x > 16 && e[0] == 10));
                        expected = Math.max(expected, 15 - distance - (blocked ? 2 : 0));
                    }
                    assertEquals(Math.max(0, expected), grid.level(x, y, z, RED), x + "," + y + "," + z);
                }
            }
        }
    }

    @Test
    public void testRedGreenAndBlueSpreadIndependently() {
        GridLightAccess grid = new GridLightAccess(31, 7, 7, false);
        LightEngine engine = new LightEngine(grid);
        grid.solid[grid.index(5, 3, 3)] = true;
        grid.emission[grid.index(5, 3, 3)] = pack(0, 12, 0, 0);
        grid.solid[grid.index(25, 3, 3)] = true;
        grid.emission[grid.index(25, 3, 3)] = pack(0, 0, 0, 10);
        engine.emissionChanged(5, 3, 3);
        engine.emissionChanged(25, 3, 3);
        engine.runToCompletion();

        assertEquals(11, grid.level(6, 3, 3, RED));
        assertEquals(0, grid.level(6, 3, 3, BLUE));
        assertEquals(9, grid.level(24, 3, 3, BLUE));
        assertEquals(0, grid.level(24, 3, 3, RED));
        // Halfway, each color has fallen off on its own schedule.
        assertEquals(Math.max(0, 12 - 10), grid.level(15, 3, 3, RED));
        assertEquals(0, grid.level(15, 3, 3, BLUE));
        assertEquals(0, grid.level(15, 3, 3, GREEN));
    }

    @Test
    public void testSkyLightRunsDownAShaftAndSpreadsAtTheBottom() {
        // Solid rock with a 1x1 shaft from the top down to a flat cave at y = 1..2.
        GridLightAccess grid = new GridLightAccess(21, 20, 21, true);
        for (int x = 0; x < 21; x++) {
            for (int y = 0; y < 20; y++) {
                for (int z = 0; z < 21; z++) {
                    boolean shaft = x == 10 && z == 10 && y >= 1;
                    boolean cave = y == 1 || y == 2;
                    grid.solid[grid.index(x, y, z)] = !shaft && !cave;
                }
            }
        }
        grid.relightFromScratch();

        for (int y = 1; y < 20; y++) {
            assertEquals(MAX, grid.level(10, y, 10, SKY), "full sky down the shaft at y=" + y);
        }
        for (int d = 1; d <= 9; d++) {
            assertEquals(MAX - d, grid.level(10 + d, 1, 10, SKY), "spreading along the cave floor, " + d + " out");
            assertEquals(MAX - d, grid.level(10, 2, 10 - d, SKY));
        }
        assertEquals(0, grid.level(0, 5, 0, SKY), "inside the rock");
    }

    @Test
    public void testOpeningAndClosingAShaftLetsSkyInAndOut() {
        // A closed cave under a one-point-thick roof.
        GridLightAccess grid = new GridLightAccess(15, 10, 15, true);
        for (int x = 0; x < 15; x++) {
            for (int y = 0; y < 10; y++) {
                for (int z = 0; z < 15; z++) {
                    grid.solid[grid.index(x, y, z)] = y == 0 || y >= 5;
                }
            }
        }
        grid.relightFromScratch();
        assertEquals(0, grid.level(7, 2, 7, SKY));

        LightEngine engine = new LightEngine(grid);
        for (int y = 5; y < 10; y++) {
            grid.solid[grid.index(7, y, 7)] = false;
            engine.pointBecameTransparent(7, y, 7);
        }
        engine.runToCompletion();
        assertEquals(MAX, grid.level(7, 1, 7, SKY), "sky pours in");
        assertEquals(MAX - 3, grid.level(10, 1, 7, SKY));

        grid.solid[grid.index(7, 9, 7)] = true;
        engine.pointBecameOpaque(7, 9, 7);
        engine.runToCompletion();
        for (int value : grid.light) {
            assertEquals(0, PackedLight.sky(value), "capped again: the cave goes dark");
        }
    }

    @Test
    public void testIncrementalEditsEqualRelightingFromScratch() {
        for (int seed = 0; seed < 6; seed++) {
            Random random = new Random(seed);
            GridLightAccess incremental = new GridLightAccess(14, 14, 14, true);
            for (int i = 0; i < incremental.solid.length; i++) {
                incremental.solid[i] = random.nextFloat() < 0.35F;
                if (incremental.solid[i] && random.nextFloat() < 0.02F) {
                    incremental.emission[i] = randomEmission(random);
                }
            }
            incremental.relightFromScratch();
            LightEngine engine = new LightEngine(incremental);

            // Batches of edits, run after each batch, so drains and refills interleave.
            for (int batch = 0; batch < 40; batch++) {
                int edits = 1 + random.nextInt(6);
                for (int e = 0; e < edits; e++) {
                    int x = random.nextInt(14), y = random.nextInt(14), z = random.nextInt(14);
                    int i = incremental.index(x, y, z);
                    int kind = random.nextInt(3);
                    if (kind == 0) {
                        boolean solid = !incremental.solid[i];
                        incremental.solid[i] = solid;
                        if (solid) {
                            engine.pointBecameOpaque(x, y, z);
                        } else {
                            engine.pointBecameTransparent(x, y, z);
                        }
                    } else if (kind == 1 && incremental.solid[i]) {
                        incremental.emission[i] = random.nextBoolean() ? randomEmission(random) : 0;
                        engine.emissionChanged(x, y, z);
                    } else {
                        // Dig a vertical run, as a brush would.
                        for (int yy = y; yy < Math.min(14, y + 4); yy++) {
                            int j = incremental.index(x, yy, z);
                            if (incremental.solid[j]) {
                                incremental.solid[j] = false;
                                engine.pointBecameTransparent(x, yy, z);
                            }
                        }
                    }
                }
                engine.runToCompletion();
            }

            GridLightAccess scratch = new GridLightAccess(14, 14, 14, true);
            System.arraycopy(incremental.solid, 0, scratch.solid, 0, scratch.solid.length);
            System.arraycopy(incremental.emission, 0, scratch.emission, 0, scratch.emission.length);
            scratch.relightFromScratch();
            for (int i = 0; i < scratch.light.length; i++) {
                assertEquals(scratch.light[i], incremental.light[i], "seed " + seed + ", point " + i);
            }
        }
    }

    @Test
    public void testABudgetedRunCarriesOverToTheSameResult() {
        GridLightAccess budgeted = boxWithEmitter(33, pack(0, 15, 15, 15));
        LightEngine engine = new LightEngine(budgeted);
        engine.emissionChanged(16, 16, 16);
        int runs = 0;
        while (!engine.run(System.nanoTime())) {
            runs++;
            assertTrue(runs < 1_000_000);
        }
        GridLightAccess full = boxWithEmitter(33, pack(0, 15, 15, 15));
        full.relightFromScratch();
        assertArrayEquals(full.light, budgeted.light);
        assertFalse(engine.hasWork());
    }

    private static int randomEmission(Random random) {
        return pack(0, 4 + random.nextInt(12), random.nextInt(16), random.nextInt(16));
    }
}
