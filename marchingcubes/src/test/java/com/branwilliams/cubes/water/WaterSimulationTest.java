package com.branwilliams.cubes.water;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The water automaton on synthetic grids: it conserves water, fills basins to the level their volume predicts, runs
 * downhill, evens out connected vessels through pressure, settles, and doesn't depend on processing order.
 */
public class WaterSimulationTest {

    /** A closed 8 x 8 basin, 12 deep, with a solid floor and walls. */
    private static GridWaterAccess basin() {
        GridWaterAccess grid = new GridWaterAccess(10, 14, 10);
        grid.fillSolid(0, 0, 0, 9, 0, 9);
        grid.fillSolid(0, 0, 0, 0, 13, 9);
        grid.fillSolid(9, 0, 0, 9, 13, 9);
        grid.fillSolid(0, 0, 0, 9, 13, 0);
        grid.fillSolid(0, 0, 9, 9, 13, 9);
        return grid;
    }

    @Test
    public void testPouredWaterFillsABasinLevelAndSettles() {
        GridWaterAccess grid = basin();
        WaterSimulation simulation = new WaterSimulation(grid);
        // 160 cells of water dropped from near the top, piled in one corner: 2.5 layers of the 64-cell floor.
        int dropped = 0;
        for (int y = 12; y >= 1 && dropped < 160; y--) {
            for (int x = 1; x <= 4 && dropped < 160; x++) {
                for (int z = 1; z <= 4 && dropped < 160; z++) {
                    grid.water[grid.index(x, y, z)] = WATER_FULL;
                    simulation.wakeAround(x, y, z);
                    dropped++;
                }
            }
        }
        long before = grid.total();
        int ticks = simulation.runUntilSettled(20_000);
        assertTrue(simulation.isSettled(), "settled after " + ticks + " ticks");
        assertEquals(before, grid.total() + simulation.getLost(), "water is conserved");
        assertTrue(simulation.getLost() < WATER_FULL, "almost nothing dried: " + simulation.getLost());

        // Every column holds the same amount, give or take a little.
        for (int x = 1; x <= 8; x++) {
            for (int z = 1; z <= 8; z++) {
                assertEquals(2.5, grid.columnCells(x, z), 0.1, "column " + x + "," + z);
            }
        }
        // Compression makes deeper points hold more, but not much.
        assertTrue(grid.water[grid.index(4, 1, 4)] > grid.water[grid.index(4, 2, 4)]);
        assertTrue(grid.water[grid.index(4, 1, 4)] < WATER_FULL * 11 / 10);
    }

    @Test
    public void testWaterRunsDownASlope() {
        // A staircase falling toward +x, with a pool at the bottom.
        GridWaterAccess grid = new GridWaterAccess(12, 10, 3);
        for (int x = 0; x < 12; x++) {
            int ground = Math.max(1, 8 - x);
            grid.fillSolid(x, 0, 0, x, ground - 1, 2);
        }
        WaterSimulation simulation = new WaterSimulation(grid);
        for (int i = 0; i < 6; i++) {
            simulation.pour(0, 8, 1, WATER_FULL);
            simulation.runUntilSettled(50);
        }
        simulation.runUntilSettled(20_000);
        double top = 0, bottom = 0;
        for (int z = 0; z < 3; z++) {
            for (int x = 0; x < 4; x++) {
                top += grid.columnCells(x, z);
            }
            // The flat bottom starts at x = 7.
            for (int x = 7; x < 12; x++) {
                bottom += grid.columnCells(x, z);
            }
        }
        assertTrue(bottom > 5.5, "the water ended up at the bottom: " + bottom);
        assertTrue(top < 0.2, "little is left at the top: " + top);
    }

    @Test
    public void testPressureEvensOutConnectedVessels() {
        // A U-tube: two 1x1 shafts joined along the floor; water poured into the left one.
        GridWaterAccess grid = new GridWaterAccess(7, 14, 3);
        grid.fillSolid(0, 0, 0, 6, 13, 2);
        for (int y = 1; y < 14; y++) {
            grid.solid[grid.index(1, y, 1)] = false;
            grid.solid[grid.index(5, y, 1)] = false;
        }
        for (int x = 1; x <= 5; x++) {
            grid.solid[grid.index(x, 1, 1)] = false;
        }
        WaterSimulation simulation = new WaterSimulation(grid);
        // 5 (floor) + 2 x 5 (both shafts) cells.
        for (int y = 1; y <= 11; y++) {
            grid.water[grid.index(1, y, 1)] = WATER_FULL;
        }
        for (int i = 0; i < 4; i++) {
            grid.water[grid.index(1, 12, 1)] += WATER_FULL;
        }
        simulation.wakeAround(1, 12, 1);
        for (int y = 1; y <= 11; y++) {
            simulation.wake(1, y, 1);
        }
        simulation.runUntilSettled(100_000);
        double left = grid.columnCells(1, 1);
        double right = grid.columnCells(5, 1);
        assertTrue(right > 3.0, "water rose in the right arm: " + right);
        // Columns even out to the unit, but sideways differences under ten units don't move, and under water ten units
        // is an eighth of a cell of head: the four steps of the floor can leave the arms about half a cell apart.
        assertEquals(left, right, 1.0, "the arms end at about the same level");
    }

    @Test
    public void testTheResultDoesNotDependOnProcessingOrder() {
        GridWaterAccess first = basin();
        GridWaterAccess second = basin();
        Random random = new Random(3);
        List<int[]> pours = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            pours.add(new int[] {1 + random.nextInt(8), 1 + random.nextInt(12), 1 + random.nextInt(8)});
        }
        WaterSimulation a = new WaterSimulation(first);
        for (int[] p : pours) {
            first.water[first.index(p[0], p[1], p[2])] += WATER_FULL;
            a.wakeAround(p[0], p[1], p[2]);
        }
        List<int[]> shuffled = new ArrayList<>(pours);
        Collections.shuffle(shuffled, new Random(9));
        WaterSimulation b = new WaterSimulation(second);
        for (int[] p : pours) {
            second.water[second.index(p[0], p[1], p[2])] += WATER_FULL;
        }
        for (int[] p : shuffled) {
            b.wakeAround(p[0], p[1], p[2]);
        }
        for (int tick = 0; tick < 200; tick++) {
            a.tick();
            b.tick();
        }
        assertArrayEquals(first.water, second.water);
    }

    @Test
    public void testWaterAtRestStaysAtRest() {
        // A sea generated as the generator does: full cells plus the compression of the water above.
        GridWaterAccess grid = new GridWaterAccess(6, 10, 6);
        grid.fillSolid(0, 0, 0, 5, 0, 5);
        int seaLevel = 8;
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 6; z++) {
                for (int y = 1; y < seaLevel; y++) {
                    grid.water[grid.index(x, y, z)] = WATER_FULL + (seaLevel - 1 - y) * WaterSimulation.COMPRESSION;
                }
            }
        }
        int[] before = grid.water.clone();
        WaterSimulation simulation = new WaterSimulation(grid);
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 6; z++) {
                for (int y = 1; y < seaLevel; y++) {
                    simulation.wake(x, y, z);
                }
            }
        }
        simulation.tick();
        assertArrayEquals(before, grid.water, "nothing moved");
        assertTrue(simulation.isSettled(), "and nothing stays awake");
    }

    @Test
    public void testDisplacedWaterIsKept() {
        GridWaterAccess grid = basin();
        WaterSimulation simulation = new WaterSimulation(grid);
        for (int x = 1; x <= 8; x++) {
            for (int z = 1; z <= 8; z++) {
                grid.water[grid.index(x, 1, z)] = WATER_FULL;
            }
        }
        long before = grid.total();
        // Raise the floor under the middle of the pool.
        for (int x = 3; x <= 5; x++) {
            for (int z = 3; z <= 5; z++) {
                grid.solid[grid.index(x, 1, z)] = true;
                simulation.opacityChanged(x, 1, z, true);
            }
        }
        assertEquals(before, grid.total(), "pushed up, not lost");
        simulation.runUntilSettled(20_000);
        assertEquals(before, grid.total() + simulation.getLost());
        assertEquals(0, grid.water[grid.index(4, 1, 4)], "nothing inside the raised floor");
    }

    @Test
    public void testThinFilmsDryUp() {
        GridWaterAccess grid = new GridWaterAccess(40, 3, 40);
        grid.fillSolid(0, 0, 0, 39, 0, 39);
        WaterSimulation simulation = new WaterSimulation(grid);
        simulation.pour(20, 1, 20, WATER_FULL / 4);
        simulation.runUntilSettled(20_000);
        assertTrue(simulation.isSettled());
        assertEquals(WATER_FULL / 4, grid.total() + simulation.getLost());
    }
}
