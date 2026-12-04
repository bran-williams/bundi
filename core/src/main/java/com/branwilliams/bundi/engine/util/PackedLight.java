package com.branwilliams.bundi.engine.util;

/**
 * Light levels packed into 16 bits, four channels of 0 to {@link #MAX}:
 * <pre>
 * ssss rrrr gggg bbbb
 * </pre>
 * {@code s} is sky light; {@code r}, {@code g} and {@code b} are colored block light. Channels are numbered
 * {@link #SKY}, {@link #RED}, {@link #GREEN} and {@link #BLUE}, so code can loop over them.
 */
public final class PackedLight {

    /** The brightest level of a channel. */
    public static final int MAX = 15;

    public static final int SKY = 0;

    public static final int RED = 1;

    public static final int GREEN = 2;

    public static final int BLUE = 3;

    public static final int CHANNELS = 4;

    /** Full sky light and no block light. */
    public static final int FULL_SKY = MAX << 12;

    private PackedLight() {}

    private static int shift(int channel) {
        return (3 - channel) * 4;
    }

    private static int clamp(int level) {
        return Math.max(0, Math.min(MAX, level));
    }

    /**
     * Packs four levels, each clamped to 0..{@link #MAX}.
     * */
    public static int pack(int sky, int red, int green, int blue) {
        return clamp(sky) << 12 | clamp(red) << 8 | clamp(green) << 4 | clamp(blue);
    }

    /**
     * @return The level of one channel.
     * */
    public static int get(int light, int channel) {
        return (light >>> shift(channel)) & 0xF;
    }

    /**
     * @return The light with one channel replaced, clamped to 0..{@link #MAX}.
     * */
    public static int with(int light, int channel, int level) {
        int shift = shift(channel);
        return (light & ~(0xF << shift)) | clamp(level) << shift;
    }

    public static int sky(int light) {
        return get(light, SKY);
    }

    public static int red(int light) {
        return get(light, RED);
    }

    public static int green(int light) {
        return get(light, GREEN);
    }

    public static int blue(int light) {
        return get(light, BLUE);
    }

    /**
     * @return The block light (red, green and blue) without the sky channel.
     * */
    public static int block(int light) {
        return light & 0x0FFF;
    }

    /**
     * @return The brighter of each channel.
     * */
    public static int max(int a, int b) {
        return pack(Math.max(sky(a), sky(b)), Math.max(red(a), red(b)), Math.max(green(a), green(b)),
                Math.max(blue(a), blue(b)));
    }
}
