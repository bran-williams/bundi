package com.branwilliams.cubes.water;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class LongIntMapTest {

    @Test
    public void testTheTableShrinksAfterAFlood() {
        LongIntMap map = new LongIntMap(64);
        int small = map.capacity();
        for (long key = 0; key < 100_000; key++) {
            map.addKey(key);
        }
        int flooded = map.capacity();
        assertTrue(flooded > small * 100);
        map.clear();
        for (int tick = 0; tick < 150; tick++) {
            for (long key = 0; key < 10; key++) {
                map.add(key, 1);
            }
            map.clear();
        }
        assertTrue(map.capacity() < flooded / 100, "the table shrank: " + map.capacity());
        // It still works.
        map.add(5L, 3);
        map.add(5L, 4);
        assertEquals(7, map.get(5L));
        assertEquals(1, map.size());
    }

    @Test
    public void testABusyTableKeepsItsSize() {
        LongIntMap map = new LongIntMap(64);
        for (int tick = 0; tick < 300; tick++) {
            for (long key = 0; key < 5_000; key++) {
                map.addKey(key);
            }
            map.clear();
        }
        int capacity = map.capacity();
        for (long key = 0; key < 5_000; key++) {
            map.addKey(key);
        }
        assertEquals(capacity, map.capacity(), "no shrinking and regrowing while it stays busy");
    }
}
