package com.branwilliams.cubes.water;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static com.branwilliams.cubes.water.WaterTextures.SIZE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The generated water textures tile, and the foam pattern is spread evenly (so a foam amount is its coverage).
 */
public class WaterTexturesTest {

    /** The largest step between neighboring texels, across the interior and across the wrap. */
    private static double[] steps(float[] values) {
        double interior = 0, wrap = 0;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE - 1; x++) {
                interior = Math.max(interior, Math.abs(values[y * SIZE + x + 1] - values[y * SIZE + x]));
            }
            wrap = Math.max(wrap, Math.abs(values[y * SIZE] - values[y * SIZE + SIZE - 1]));
        }
        for (int x = 0; x < SIZE; x++) {
            wrap = Math.max(wrap, Math.abs(values[x] - values[(SIZE - 1) * SIZE + x]));
        }
        return new double[] {interior, wrap};
    }

    @Test
    public void testTheNoiseTiles() {
        double[] fbm = steps(WaterTextures.fbm(new Random(3), 4, 5));
        assertTrue(fbm[1] <= fbm[0] * 1.5, "fBm wraps as smoothly as it varies: " + fbm[1] + " vs " + fbm[0]);
        double[] cells = steps(WaterTextures.cellWalls(new Random(3), 7));
        assertTrue(cells[1] <= cells[0] * 1.5, "cells wrap: " + cells[1] + " vs " + cells[0]);
    }

    @Test
    public void testTheFoamCoversWhatItsAmountSays() {
        float[] foam = WaterTextures.foam(new Random(9));
        for (float threshold : new float[] {0.1F, 0.3F, 0.7F}) {
            int above = 0;
            for (float value : foam) {
                if (value > 1F - threshold) {
                    above++;
                }
            }
            assertEquals(threshold, above / (double) foam.length, 0.02, "coverage at " + threshold);
        }
    }
}
