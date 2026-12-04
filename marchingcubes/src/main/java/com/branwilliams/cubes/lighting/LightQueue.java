package com.branwilliams.cubes.lighting;

/**
 * A growable ring buffer of packed grid positions, each with a light level. Primitive arrays only, so queueing
 * allocates nothing once the buffer is large enough.
 * <br/><br/>
 * Positions pack X and Z into 26 signed bits each (about ±33 million grid points) and Y into 12 unsigned bits (0 to
 * 4095).
 */
final class LightQueue {

    private long[] positions;

    private byte[] levels;

    private int head;

    private int size;

    LightQueue(int capacity) {
        int power = Integer.highestOneBit(Math.max(16, capacity - 1)) << 1;
        positions = new long[power];
        levels = new byte[power];
    }

    static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    static int unpackX(long packed) {
        return (int) (packed >> 38);
    }

    static int unpackY(long packed) {
        return (int) (packed & 0xFFF);
    }

    static int unpackZ(long packed) {
        return (int) ((packed << 26) >> 38);
    }

    void push(long position, int level) {
        if (size == positions.length) {
            grow();
        }
        int tail = (head + size) & (positions.length - 1);
        positions[tail] = position;
        levels[tail] = (byte) level;
        size++;
    }

    void push(int x, int y, int z, int level) {
        push(pack(x, y, z), level);
    }

    long peekPosition() {
        return positions[head];
    }

    int peekLevel() {
        return levels[head];
    }

    void pop() {
        head = (head + 1) & (positions.length - 1);
        size--;
    }

    boolean isEmpty() {
        return size == 0;
    }

    int size() {
        return size;
    }

    void clear() {
        head = 0;
        size = 0;
    }

    private void grow() {
        int capacity = positions.length;
        long[] newPositions = new long[capacity * 2];
        byte[] newLevels = new byte[capacity * 2];
        int firstRun = capacity - head;
        System.arraycopy(positions, head, newPositions, 0, firstRun);
        System.arraycopy(levels, head, newLevels, 0, firstRun);
        System.arraycopy(positions, 0, newPositions, firstRun, head);
        System.arraycopy(levels, 0, newLevels, firstRun, head);
        positions = newPositions;
        levels = newLevels;
        head = 0;
    }

    @Override
    public String toString() {
        return "LightQueue{size=" + size + ", capacity=" + positions.length + '}';
    }
}
