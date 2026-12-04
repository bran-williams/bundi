package com.branwilliams.bundi.voxel.util;

import com.branwilliams.bundi.engine.util.PackedLight;

import java.util.function.BiFunction;

import static com.branwilliams.bundi.voxel.VoxelConstants.*;

/**
 * Light is stored as follows in 16 bits:
 * <br/> <br/>
 * <pre>
 * ssss rrrr gggg bbbb
 * </pre>
 *
 * This allows 0-15 values for R, G, and B channels.
 * The 'SSSS' values are reserved for sun, giving an optional sunlight value.
 * <br/> <br/>
 * The layout is defined by core's {@link PackedLight}; packing and unpacking delegate to it.
 *
 * */
public final class LightUtils {

    private LightUtils() {}

    public static int pack(int r, int g, int b) {
        return PackedLight.pack(0, r, g, b);
    }

    public static int packSun(int sun, int light) {
        return PackedLight.with(PackedLight.block(light), PackedLight.SKY, sun);
    }

    public static int unpackSun(int light) {
        return PackedLight.sky(light);
    }

    public static int unpackRed(int light) {
        return PackedLight.red(light);
    }

    public static int unpackGreen(int light) {
        return PackedLight.green(light);
    }

    public static int unpackBlue(int light) {
        return PackedLight.blue(light);
    }

    public static boolean hasSunLight(int light) {
        return unpackSun(light) > ZERO_LIGHT;
    }

    public static boolean hasMaxSunLight(int light) {
        return unpackSun(light) >= MAX_LIGHT;
    }


    public static boolean hasNoSunLight(int light) {
        return unpackSun(light) == ZERO_LIGHT;
    }

    public static boolean hasLight(int light) {
        int lightWithoutSun = packSun(ZERO_LIGHT, light);
        return lightWithoutSun > ZERO_LIGHT;
    }

    public static boolean hasNoLight(int light) {
        int lightWithoutSun = packSun(ZERO_LIGHT, light);
        return lightWithoutSun == ZERO_LIGHT;
    }

    /**
     * Adds the r, g, and b values to the light while retaining its sunlight value.
     * */
    public static int addRGBToLight(int light, int r, int g, int b) {
        int sun = unpackSun(light);
        return packSun(sun, pack(unpackRed(light) + r, unpackGreen(light) + g, unpackBlue(light) + b));
    }

    /**
     * Decreases every channel of light by the amount provided.
     * */
    public static int decrementByAmount(int light, int amount) {
        return addRGBToLight(light, -amount, -amount, -amount);
    }

    /**
     * Returns the opposite of zeroChannels - will compare brightest with toZero and will set the r, g, and b values if
     * brightest has a value lower than toZero.
     * */
    public static int getRemovedChannels(int lightToRemove, int light) {
        int r = unpackRed(light);
        int g = unpackGreen(light);
        int b = unpackBlue(light);

        if (unpackRed(lightToRemove) < r) {
            r = MIN_LIGHT;
        }
        if (unpackGreen(lightToRemove) < g) {
            g = MIN_LIGHT;
        }
        if (unpackBlue(lightToRemove) < b) {
            b = MIN_LIGHT;
        }

        return pack(r, g, b);
    }

    /**
     * Removes rgb values from 'light' if 'lightToRemove' has larger rgb values
     * */
    public static int removeLight(int lightToRemove, int light) {
        int r = unpackRed(light);
        int g = unpackGreen(light);
        int b = unpackBlue(light);

        if (unpackRed(lightToRemove) >= r) {
            r = MIN_LIGHT;
        }
        if (unpackGreen(lightToRemove) >= g) {
            g = MIN_LIGHT;
        }
        if (unpackBlue(lightToRemove) >= b) {
            b = MIN_LIGHT;
        }
        int sun = unpackSun(light);

        return packSun(sun, pack(r, g, b));
    }

    /**
     * Takes the max value from each r, g, and b channels of light.
     * */
    public static int maxLight(int light, int otherLight) {
        int sun = unpackSun(otherLight);
        int newLight = pack(Math.max(unpackRed(light), unpackRed(otherLight)),
                Math.max(unpackGreen(light), unpackGreen(otherLight)),
                Math.max(unpackBlue(light), unpackBlue(otherLight)));
        return packSun(sun, newLight);
    }

    /**
     * @return True if any channel in light is brighter than otherLight.
     * */
    public static boolean isAnyChannelBrighterThan(int light, int otherLight) {
        return isAnyChannelBlank((l, o) -> l > o, light, otherLight);
    }

    /**
     * @return True if any channel in light is brighter or equal to otherLight.
     * */
    public static boolean isAnyChannelBrighterOrEqualTo(int light, int otherLight) {
        return isAnyChannelBlank((l, o) -> l >= o, light, otherLight);
    }

    /**
     * @return True if the comparator likes any comparisons between the r,g, and b channels of each light.
     * */
    public static boolean isAnyChannelBlank(BiFunction<Integer, Integer, Boolean> comparator, int light,
                                            int otherLight) {
        return comparator.apply(unpackRed(light), unpackRed(otherLight))
                || comparator.apply(unpackGreen(light), unpackGreen(otherLight))
                || comparator.apply(unpackBlue(light), unpackBlue(otherLight));
    }

    public static int average(int total, int... lights) {
        int totalR = ZERO_LIGHT;
        int totalG = ZERO_LIGHT;
        int totalB = ZERO_LIGHT;
        int totalSun = ZERO_LIGHT;

        for (int light : lights) {
            totalR += unpackRed(light);
            totalG += unpackGreen(light);
            totalB += unpackBlue(light);
            totalSun += unpackSun(light);
        }

        return packSun(totalSun / total, pack(totalR / total, totalG / total, totalB / total));
    }

}
