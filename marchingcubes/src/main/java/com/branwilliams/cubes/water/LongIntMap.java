package com.branwilliams.cubes.water;

import java.util.Arrays;

/**
 * An open-addressing hash map from {@code long} keys to {@code int} values, with no boxing. Keys are kept in insertion
 * order for iteration ({@link #keyAt}), which makes the simulation deterministic. Not thread safe.
 */
final class LongIntMap {

    private static final long EMPTY = Long.MIN_VALUE;

    private long[] keys;

    private int[] values;

    /** Slot indices in insertion order. */
    private int[] order;

    private int size;

    /** Clears in a row that found the table less than an eighth full. */
    private static final int SHRINK_AFTER_CLEARS = 100;

    /** The smallest table this map shrinks back to. */
    private final int minSlots;

    private int lowClears;

    /** The largest size seen since the table was last full enough. */
    private int recentPeak;

    LongIntMap(int capacity) {
        minSlots = slotsFor(capacity);
        allocate(minSlots);
    }

    private static int slotsFor(int capacity) {
        return Integer.highestOneBit(Math.max(16, capacity * 2 - 1)) << 1;
    }

    private void allocate(int slots) {
        keys = new long[slots];
        values = new int[slots];
        order = new int[slots / 2];
        Arrays.fill(keys, EMPTY);
    }

    private int slot(long key) {
        long hash = key * 0x9E3779B97F4A7C15L;
        int mask = keys.length - 1;
        int slot = (int) (hash ^ (hash >>> 32)) & mask;
        while (keys[slot] != EMPTY && keys[slot] != key) {
            slot = (slot + 1) & mask;
        }
        return slot;
    }

    boolean contains(long key) {
        return keys[slot(key)] == key;
    }

    int get(long key) {
        int slot = slot(key);
        return keys[slot] == key ? values[slot] : 0;
    }

    /**
     * Adds to the key's value, inserting it with 0 first if it is new.
     * */
    void add(long key, int delta) {
        int slot = slot(key);
        if (keys[slot] != key) {
            if ((size + 1) * 2 > keys.length) {
                grow();
                slot = slot(key);
            }
            keys[slot] = key;
            values[slot] = 0;
            order[size++] = slot;
        }
        values[slot] += delta;
    }

    /**
     * Inserts the key if it is new.
     *
     * @return True if it was new.
     * */
    boolean addKey(long key) {
        int slot = slot(key);
        if (keys[slot] == key) {
            return false;
        }
        add(key, 0);
        return true;
    }

    int size() {
        return size;
    }

    long keyAt(int i) {
        return keys[order[i]];
    }

    int valueAt(int i) {
        return values[order[i]];
    }

    /**
     * Empties the map. A table that has stayed less than an eighth full for {@value #SHRINK_AFTER_CLEARS} clears in a
     * row shrinks to fit what it held recently, so the memory of a flood comes back.
     * */
    void clear() {
        recentPeak = Math.max(recentPeak, size);
        if (keys.length > minSlots && recentPeak * 8 < keys.length) {
            if (++lowClears >= SHRINK_AFTER_CLEARS) {
                allocate(Math.max(minSlots, slotsFor(recentPeak * 2)));
                size = 0;
                lowClears = 0;
                recentPeak = 0;
                return;
            }
        } else {
            lowClears = 0;
            recentPeak = 0;
        }
        if (size > 0) {
            Arrays.fill(keys, EMPTY);
            size = 0;
        }
    }

    /**
     * @return The number of slots in the table.
     * */
    int capacity() {
        return keys.length;
    }

    private void grow() {
        long[] oldKeys = keys;
        int[] oldValues = values;
        int[] oldOrder = order;
        int oldSize = size;
        keys = new long[oldKeys.length * 2];
        values = new int[oldKeys.length * 2];
        order = new int[oldKeys.length];
        Arrays.fill(keys, EMPTY);
        size = 0;
        for (int i = 0; i < oldSize; i++) {
            int oldSlot = oldOrder[i];
            int slot = slot(oldKeys[oldSlot]);
            keys[slot] = oldKeys[oldSlot];
            values[slot] = oldValues[oldSlot];
            order[size++] = slot;
        }
    }
}
