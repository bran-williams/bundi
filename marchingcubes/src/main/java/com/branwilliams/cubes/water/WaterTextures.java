package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.core.Destructible;
import com.branwilliams.bundi.engine.texture.Texture;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;

/**
 * The water's textures, generated once at startup, so no image assets are needed: a tileable normal map of small
 * ripples (RGB, tangent space with Z up) with a foam pattern in alpha.
 * <ul>
 *     <li><b>Normals</b> come from tileable gradient noise summed over octaves (fBm): no preferred direction, so no
 *     bands, even when the flow stretches it.</li>
 *     <li><b>Foam</b> is cellular (Worley) noise at two scales: high along the edges between cells, like the walls
 *     between bubbles. It is equalized so its values are spread evenly from 0 to 1: a foam amount of 0.3 covers 30%
 *     of the surface, starting with the bubble walls.</li>
 * </ul>
 */
public final class WaterTextures implements Destructible {

    public static final int SIZE = 256;

    /** The typical slope of the normal map. */
    private static final double RMS_SLOPE = 0.35;

    private final Texture normals;

    public WaterTextures(long seed) {
        float[] height = fbm(new Random(seed), 4, 5);
        float[] foam = foam(new Random(seed + 1));
        double slopeScale = slopeScale(height);
        ByteBuffer pixels = MemoryUtil.memAlloc(SIZE * SIZE * 4);
        try {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    double dx = (height[index(x + 1, y)] - height[index(x - 1, y)]) * 0.5 * slopeScale;
                    double dy = (height[index(x, y + 1)] - height[index(x, y - 1)]) * 0.5 * slopeScale;
                    double length = Math.sqrt(dx * dx + dy * dy + 1);
                    pixels.put(toByte(-dx / length));
                    pixels.put(toByte(-dy / length));
                    pixels.put(toByte(1 / length));
                    pixels.put((byte) Math.round(foam[index(x, y)] * 255F));
                }
            }
            pixels.flip();
        } catch (RuntimeException e) {
            MemoryUtil.memFree(pixels);
            throw e;
        }
        // The texture frees the buffer once it has uploaded it.
        normals = new Texture(pixels, SIZE, SIZE, true, Texture.TextureType.COLOR8);
        normals.bind();
        normals.repeatEdges();
        normals.linearFilter(true);
        Texture.unbind(normals);
    }

    private static int index(int x, int y) {
        return Math.floorMod(y, SIZE) * SIZE + Math.floorMod(x, SIZE);
    }

    /**
     * @return The scale that gives the height field's slopes (per texel) the typical slope {@link #RMS_SLOPE}.
     * */
    private static double slopeScale(float[] height) {
        double sum = 0;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                double dx = (height[index(x + 1, y)] - height[index(x - 1, y)]) * 0.5;
                double dy = (height[index(x, y + 1)] - height[index(x, y - 1)]) * 0.5;
                sum += dx * dx + dy * dy;
            }
        }
        double rms = Math.sqrt(sum / (SIZE * SIZE));
        return rms == 0 ? 0 : RMS_SLOPE / rms;
    }

    /**
     * @return Tileable fBm: gradient noise with {@code baseCells} lattice cells across the tile, doubling per octave,
     * each octave half as strong.
     * */
    static float[] fbm(Random random, int baseCells, int octaves) {
        float[] out = new float[SIZE * SIZE];
        double amplitude = 1;
        for (int octave = 0; octave < octaves; octave++) {
            int cells = baseCells << octave;
            GradientNoise noise = new GradientNoise(random, cells);
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    out[y * SIZE + x] += (float) (amplitude * noise.at(x * cells / (double) SIZE,
                            y * cells / (double) SIZE));
                }
            }
            amplitude *= 0.5;
        }
        return out;
    }

    /**
     * @return The foam pattern: bubble walls at two scales with a little fBm, equalized to spread evenly over 0..1.
     * */
    static float[] foam(Random random) {
        float[] large = cellWalls(random, 7);
        float[] small = cellWalls(random, 17);
        float[] noise = fbm(random, 8, 3);
        float[] raw = new float[SIZE * SIZE];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = large[i] * 0.6F + small[i] * 0.4F + noise[i] * 0.15F;
        }
        return equalize(raw);
    }

    /**
     * @return Tileable cellular noise: one jittered point per cell; high near the walls between neighboring points
     * (where the nearest two are about as near), low at the centers.
     * */
    static float[] cellWalls(Random random, int cells) {
        double[] px = new double[cells * cells], py = new double[cells * cells];
        for (int i = 0; i < px.length; i++) {
            px[i] = random.nextDouble();
            py[i] = random.nextDouble();
        }
        float[] out = new float[SIZE * SIZE];
        double cellSize = SIZE / (double) cells;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                double fx = x / cellSize, fy = y / cellSize;
                int cx = (int) Math.floor(fx), cy = (int) Math.floor(fy);
                double nearest = Double.MAX_VALUE, second = Double.MAX_VALUE;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx, ny = cy + dy;
                        int cell = Math.floorMod(ny, cells) * cells + Math.floorMod(nx, cells);
                        double ox = nx + px[cell] - fx, oy = ny + py[cell] - fy;
                        double distance = Math.sqrt(ox * ox + oy * oy);
                        if (distance < nearest) {
                            second = nearest;
                            nearest = distance;
                        } else if (distance < second) {
                            second = distance;
                        }
                    }
                }
                out[y * SIZE + x] = (float) -(second - nearest);
            }
        }
        return out;
    }

    /**
     * @return Each value replaced by its rank, from 0 to 1, so the values are spread evenly.
     * */
    static float[] equalize(float[] values) {
        float[] sorted = values.clone();
        Arrays.sort(sorted);
        float[] out = new float[values.length];
        for (int i = 0; i < values.length; i++) {
            int rank = Arrays.binarySearch(sorted, values[i]);
            out[i] = rank / (float) (values.length - 1);
        }
        return out;
    }

    private static byte toByte(double unit) {
        return (byte) Math.round((unit * 0.5 + 0.5) * 255);
    }

    /**
     * Gradient (Perlin) noise on a lattice that wraps every {@code period} cells, so it tiles.
     * */
    private static final class GradientNoise {

        private final int period;

        private final double[] gradientX, gradientY;

        GradientNoise(Random random, int period) {
            this.period = period;
            gradientX = new double[period * period];
            gradientY = new double[period * period];
            for (int i = 0; i < gradientX.length; i++) {
                double angle = random.nextDouble() * Math.PI * 2;
                gradientX[i] = Math.cos(angle);
                gradientY[i] = Math.sin(angle);
            }
        }

        double at(double x, double y) {
            int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
            double fx = x - x0, fy = y - y0;
            double u = fade(fx), v = fade(fy);
            double a = corner(x0, y0, fx, fy), b = corner(x0 + 1, y0, fx - 1, fy);
            double c = corner(x0, y0 + 1, fx, fy - 1), d = corner(x0 + 1, y0 + 1, fx - 1, fy - 1);
            return lerp(lerp(a, b, u), lerp(c, d, u), v);
        }

        private double corner(int x, int y, double dx, double dy) {
            int i = Math.floorMod(y, period) * period + Math.floorMod(x, period);
            return gradientX[i] * dx + gradientY[i] * dy;
        }

        private static double fade(double t) {
            return t * t * t * (t * (t * 6 - 15) + 10);
        }

        private static double lerp(double a, double b, double t) {
            return a + (b - a) * t;
        }
    }

    /**
     * @return The normal map (RGB) with foam (A).
     * */
    public Texture getNormals() {
        return normals;
    }

    @Override
    public void destroy() {
        normals.destroy();
    }
}
