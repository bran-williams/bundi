package com.branwilliams.cubes.world;

/**
 * A grid point packed into a {@code long}: X and Z in 26 signed bits each (about ±33 million points) and Y in 12
 * unsigned bits (0 to 4095).
 */
public final class GridKey {

    private GridKey() {}

    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    public static int x(long key) {
        return (int) (key >> 38);
    }

    public static int y(long key) {
        return (int) (key & 0xFFF);
    }

    public static int z(long key) {
        return (int) ((key << 26) >> 38);
    }
}
