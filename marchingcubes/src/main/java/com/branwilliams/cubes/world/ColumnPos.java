package com.branwilliams.cubes.world;

/**
 * A column's position in the world's XZ grid of columns.
 */
public record ColumnPos(int x, int z) {

    /**
     * @return A key unique to the position, correct for negative coordinates.
     * */
    public long key() {
        return key(x, z);
    }

    public static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    public static ColumnPos fromKey(long key) {
        return new ColumnPos(keyX(key), keyZ(key));
    }

    public static int keyX(long key) {
        return (int) (key >> 32);
    }

    public static int keyZ(long key) {
        return (int) key;
    }

    /**
     * @return The Chebyshev distance in columns: the larger of the X and Z distances.
     * */
    public int distance(int otherX, int otherZ) {
        return Math.max(Math.abs(x - otherX), Math.abs(z - otherZ));
    }
}
