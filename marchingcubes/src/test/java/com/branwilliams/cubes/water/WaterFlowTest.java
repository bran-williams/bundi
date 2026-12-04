package com.branwilliams.cubes.water;

import org.junit.jupiter.api.Test;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Water that moves: falling, spilling over lips, running down slopes, and stepping diagonally out of pockets. All on
 * grids one point deep in z (z = 1, walled on both sides).
 */
public class WaterFlowTest {

    /** A grid with only the z = 1 plane open where asked; everything else solid. */
    private static GridWaterAccess plane(int sizeX, int sizeY) {
        GridWaterAccess grid = new GridWaterAccess(sizeX, sizeY, 3);
        grid.fillSolid(0, 0, 0, sizeX - 1, sizeY - 1, 2);
        return grid;
    }

    private static void open(GridWaterAccess grid, int x0, int y0, int x1, int y1) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                grid.solid[grid.index(x, y, 1)] = false;
            }
        }
    }

    private static int water(GridWaterAccess grid, int x, int y) {
        return grid.water[grid.index(x, y, 1)];
    }

    private static void put(GridWaterAccess grid, WaterSimulation simulation, int x, int y, int amount) {
        grid.water[grid.index(x, y, 1)] = amount;
        simulation.wakeAround(x, y, 1);
    }

    @Test
    public void testADropFallsACellATickAndLeavesNothingBehind() {
        GridWaterAccess grid = plane(3, 20);
        open(grid, 1, 1, 1, 19);
        WaterSimulation simulation = new WaterSimulation(grid);
        put(grid, simulation, 1, 15, 2000);
        for (int tick = 1; tick <= 14; tick++) {
            simulation.tick();
            assertEquals(2000, water(grid, 1, 15 - tick), "the whole drop is one cell lower after tick " + tick);
        }
        assertEquals(2000, grid.total());
    }

    @Test
    public void testFallingWaterBesideAWallDoesNotSpread() {
        GridWaterAccess grid = plane(4, 20);
        // Two open columns side by side: x = 1 against the wall at x = 0, and x = 2.
        open(grid, 1, 1, 2, 19);
        WaterSimulation simulation = new WaterSimulation(grid);
        put(grid, simulation, 1, 16, WATER_FULL);
        for (int tick = 0; tick < 12; tick++) {
            simulation.tick();
            for (int y = 2; y < 20; y++) {
                assertEquals(0, water(grid, 2, y), "nothing spread sideways while falling (tick " + tick + ")");
            }
        }
    }

    @Test
    public void testALakeSpillsOverALipIntoAShaft() {
        // A basin (x 1-6) beside a shaft (x 8-9), behind a wall at x = 7 that is 5 high once the lip is opened.
        GridWaterAccess grid = plane(11, 16);
        open(grid, 1, 1, 6, 15);
        open(grid, 8, 1, 9, 15);
        WaterSimulation simulation = new WaterSimulation(grid);
        for (int x = 1; x <= 6; x++) {
            for (int y = 1; y <= 9; y++) {
                grid.water[grid.index(x, y, 1)] = WATER_FULL;
            }
        }
        long before = grid.total();
        // Open the wall above y = 5: the water above the lip spills over and falls into the shaft.
        open(grid, 7, 6, 7, 15);
        for (int y = 6; y <= 15; y++) {
            simulation.wakeAround(7, y, 1);
            simulation.wakeAround(6, y, 1);
        }
        simulation.runUntilSettled(100);
        double shaftAfter100 = grid.columnCells(8, 1) + grid.columnCells(9, 1);
        int ticks = 100 + simulation.runUntilSettled(20_000);
        assertTrue(simulation.isSettled(), "it settles");
        assertEquals(before, grid.total() + simulation.getLost(), "the total holds");
        double basin = grid.columnCells(3, 1), shaft = grid.columnCells(8, 1);
        // The shaft's floor is the same as the basin's, so they end at about the same level.
        assertEquals(basin, shaft, 1.0, "both end level: basin " + basin + ", shaft " + shaft);
        assertTrue(shaftAfter100 > 8, "most of the water above the lip spilled within 100 ticks: " + shaftAfter100);
        System.out.printf("lip: %.1f cells in the shaft after 100 ticks, settled after %d ticks%n", shaftAfter100,
                ticks);
    }

    @Test
    public void testWaterRunsDownASteepSlope() {
        // Ground rising 1.7 cells per cell (about 60 degrees) from a flat pool at x >= 11.
        int sizeX = 20, sizeY = 22;
        GridWaterAccess grid = plane(sizeX, sizeY);
        for (int x = 1; x < sizeX - 1; x++) {
            int ground = Math.max(1, (int) Math.round(19 - 1.7 * x));
            open(grid, x, ground, x, sizeY - 1);
        }
        WaterSimulation simulation = new WaterSimulation(grid);
        long poured = 0;
        double downhill = 0;
        for (int tick = 0; tick < 40; tick++) {
            poured += simulation.pour(1, 19, 1, WATER_FULL / 4);
            simulation.tick();
            double[] sum = {0};
            simulation.getMotion().forEachVelocity((key, packed) -> sum[0] += WaterMotion.x(packed));
            downhill += sum[0];
        }
        assertTrue(downhill > 0, "the water's velocity points downhill (+x): " + downhill);
        simulation.runUntilSettled(20_000);
        for (int tick = 0; tick < 100; tick++) {
            simulation.tick();
        }
        assertEquals(0, simulation.getMotion().getMovingCount(), "settled water has no velocity");
        assertTrue(simulation.isSettled());
        long onSlope = 0;
        for (int x = 1; x < 11; x++) {
            for (int y = 0; y < sizeY; y++) {
                onSlope += water(grid, x, y);
            }
        }
        assertTrue(onSlope < poured / 20, "almost nothing stays on the slope: " + onSlope + " of " + poured);
        assertEquals(poured, grid.total() + simulation.getLost());
    }

    /** A pocket at (1, 3) whose only way out is diagonally down to (2, 2), through the face between them. */
    private static GridWaterAccess pocket(float betweenDensity) {
        GridWaterAccess grid = plane(5, 6);
        grid.setDensity(1, 3, 1, -1F);
        grid.setDensity(2, 2, 1, -1F);
        // The point below the pocket and the point beside it.
        grid.setDensity(1, 2, 1, betweenDensity);
        grid.setDensity(2, 3, 1, betweenDensity);
        return grid;
    }

    @Test
    public void testWaterStepsDiagonallyThroughAnOpenFace() {
        GridWaterAccess grid = pocket(0.3F);
        WaterSimulation simulation = new WaterSimulation(grid);
        put(grid, simulation, 1, 3, 2000);
        assertTrue(simulation.couldMove(1, 3, 1));
        simulation.runUntilSettled(100);
        assertEquals(0, water(grid, 1, 3), "the pocket drained");
        assertEquals(2000, water(grid, 2, 2));
    }

    @Test
    public void testAClosedFaceKeepsThePocketsWater() {
        GridWaterAccess grid = pocket(1.5F);
        WaterSimulation simulation = new WaterSimulation(grid);
        put(grid, simulation, 1, 3, 2000);
        assertFalse(simulation.couldMove(1, 3, 1));
        simulation.runUntilSettled(100);
        assertEquals(2000, water(grid, 1, 3), "the face is closed: the water stays");
    }

    @Test
    public void testNoDiagonalStepWhereAStraightPathExists() {
        GridWaterAccess grid = pocket(0.3F);
        // Open the point beside the pocket: the water spills there instead, and falls from it.
        grid.setDensity(2, 3, 1, -1F);
        WaterSimulation simulation = new WaterSimulation(grid);
        put(grid, simulation, 1, 3, 2000);
        simulation.tick();
        assertEquals(0, water(grid, 2, 2), "nothing stepped diagonally");
        assertTrue(water(grid, 2, 3) > 0, "it spilled beside");
    }

    @Test
    public void testNoDiagonalStepOutOfTheGrid() {
        GridWaterAccess grid = plane(3, 6);
        // A pocket against the grid's edge (x = 2): the target would be outside, where there is no data.
        grid.setDensity(2, 3, 1, -1F);
        grid.setDensity(2, 2, 1, 0.3F);
        WaterSimulation simulation = new WaterSimulation(grid);
        put(grid, simulation, 2, 3, 2000);
        simulation.runUntilSettled(100);
        assertEquals(2000, water(grid, 2, 3));
    }
}
