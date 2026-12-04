package com.branwilliams.cubes.world;

import com.branwilliams.cubes.lighting.LightAccess;
import com.branwilliams.bundi.engine.util.PackedLight;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Column keys and grid → column, section and local conversions, at negative coordinates and on boundaries.
 */
public class ColumnCoordinatesTest {

    @Test
    public void testKeysRoundTripAndAreUnique() {
        int[] values = {0, 1, -1, 31, -32, 1_000_000, -1_000_000, Integer.MAX_VALUE, Integer.MIN_VALUE};
        java.util.Set<Long> keys = new java.util.HashSet<>();
        for (int x : values) {
            for (int z : values) {
                ColumnPos pos = new ColumnPos(x, z);
                assertEquals(pos, ColumnPos.fromKey(pos.key()));
                assertTrue(keys.add(pos.key()), "duplicate key for " + pos);
            }
        }
        assertEquals(3, new ColumnPos(-1, 2).distance(2, 0));
    }

    @Test
    public void testGridToSectionAndLocal() {
        WorldProperties properties = new WorldProperties(4, new Vector3i(32, 32, 32), 1F, 0F);
        int[][] cases = {
                // grid, section, local
                {0, 0, 0}, {31, 0, 31}, {32, 1, 0}, {-1, -1, 31}, {-32, -1, 0}, {-33, -2, 31}, {-64, -2, 0},
                {1000, 31, 8}, {-1000, -32, 24}
        };
        for (int[] c : cases) {
            assertEquals(c[1], properties.sectionX(c[0]), "section of " + c[0]);
            assertEquals(c[2], properties.localX(c[0]), "local of " + c[0]);
            assertEquals(c[1], properties.sectionZ(c[0]));
            assertEquals(c[2], properties.localZ(c[0]));
            assertEquals(c[0], c[1] * 32 + c[2], "section * size + local is the grid coordinate");
        }
        assertEquals(128, properties.getWorldHeight());
        assertThrows(IllegalArgumentException.class, () -> new WorldProperties(4, new Vector3i(30, 32, 32), 1F, 0F));
    }

    @Test
    public void testWorldReadsAndWritesAtNegativeCoordinates() {
        MarchingCubeWorld world = TestWorlds.world(16, 2, 1, false);
        world.loadColumn(-1, -1);
        world.loadColumn(0, 0);

        world.setDensity(-1, 5, -1, 3.25F);
        assertEquals(3.25F, world.getDensity(-1, 5, -1), 1e-3F);
        TerrainSection section = world.getSectionAtGrid(-1, 5, -1);
        assertSame(world.getColumn(-1, -1).getSection(0), section);
        assertEquals(3.25F, section.getData().getDensity(15, 5, 15), 1e-3F);

        world.setMaterial(-16, 31, -16, 7);
        assertEquals(7, world.getColumn(-1, -1).getSection(1).getData().getMaterial(0, 15, 0));
        assertEquals(-16, world.getColumn(-1, -1).getSection(1).getOriginX());
    }

    @Test
    public void testSpaceWithoutDataIsAir() {
        MarchingCubeWorld world = TestWorlds.world(16, 2, 1, true);
        world.loadColumn(0, 0);
        float air = MarchingCubeWorld.outsideDensity(world.getIsoLevel());
        assertEquals(world.getIsoLevel() - MarchingCubeWorld.OUTSIDE_OFFSET, air, 1e-3F);
        assertEquals(air, world.getDensity(-1, 5, 0), "an unloaded column");
        assertEquals(air, world.getDensity(3, -1, 3), "below the world");
        assertEquals(air, world.getDensity(3, 32, 3), "above the world");
        assertFalse(world.isInside(3, 32, 3));
        assertTrue(world.isInside(3, 31, 3));

        // Writes where there is no data are ignored.
        world.setDensity(-1, 5, 0, 5F);
        assertEquals(air, world.getDensity(-1, 5, 0));

        assertEquals(LightAccess.ABSENT, world.getLight(-1, 5, 0));
        assertEquals(LightAccess.ABSENT, world.getLight(3, -1, 3));
        assertEquals(PackedLight.FULL_SKY, world.getLight(3, 32, 3), "above a loaded column is open sky");
    }

    @Test
    public void testEditsNearBordersDirtyTheNeighborsThatReadThem() {
        MarchingCubeWorld world = TestWorlds.world(16, 2, 1, false);
        world.loadArea(0, 0, 1);
        for (ChunkColumn column : world.getColumns()) {
            for (TerrainSection section : column.getSections()) {
                section.meshApplied(section.getEditVersion(), false);
            }
        }
        // (0, 15, 0) is in section (0, 0, 0), within 2 of its low X and Z faces and its top face.
        world.markDirtyAround(0, 15, 0);
        assertEquals(8, world.getDirtySections().size(), "the 2 x 2 x 2 sections around the corner");
        assertTrue(world.getDirtySections().contains(world.getSection(-1, 1, -1)));
        assertTrue(world.getDirtySections().contains(world.getSection(0, 0, 0)));
        assertFalse(world.getDirtySections().contains(world.getSection(1, 0, 0)));
    }
}
