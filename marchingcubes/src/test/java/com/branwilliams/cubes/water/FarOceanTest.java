package com.branwilliams.cubes.water;

import com.branwilliams.cubes.terrain.LayeredMaterialRule;
import com.branwilliams.cubes.terrain.NoiseTerrainGenerator;
import com.branwilliams.cubes.world.ColumnGenerator;
import com.branwilliams.cubes.world.ColumnState;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import com.branwilliams.cubes.world.WorldProperties;
import org.joml.Vector3f;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class FarOceanTest {

    /** Ground at y = 9.5 for x < 64, and at 30.5 (land) beyond. */
    private static MarchingCubeWorld world(int seaLevel) {
        MarchingCubeWorld world = new MarchingCubeWorld(new WorldProperties(2, new Vector3i(16), 1F, 0F),
                new NoiseTerrainGenerator((x, y, z, iso) -> ((x < 64 ? 9.5F : 30.5F) - y) * 0.5F, 0F,
                        new LayeredMaterialRule().layer(1, 2).bottom(2)));
        world.getColumnGenerator().setSeaLevel(seaLevel);
        return world;
    }

    private static FarOcean settle(MarchingCubeWorld world) {
        FarOcean far = new FarOcean();
        for (int frame = 0; frame < 40; frame++) {
            far.update(world, new Vector3f(8F, 20F, 8F), 1, 0.1);
        }
        return far;
    }

    @Test
    public void testTheFarSeaCoversSeaColumnsThatAreNotDrawn() {
        MarchingCubeWorld world = world(14);
        world.loadColumn(0, 0).setState(ColumnState.READY);
        WaterMeshData mesh = settle(world).getMesh();
        assertFalse(mesh.isEmpty());
        for (int v = 0; v < mesh.vertexCount(); v++) {
            assertEquals(13.5F, mesh.positions()[v * 3 + 1], 1e-5F, "at the generated sea's level");
        }
        for (int quad = 0; quad < mesh.vertexCount() / 4; quad++) {
            float minX = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
            for (int c = 0; c < 4; c++) {
                minX = Math.min(minX, mesh.positions()[(quad * 4 + c) * 3]);
                minZ = Math.min(minZ, mesh.positions()[(quad * 4 + c) * 3 + 2]);
            }
            assertTrue(minX < 64F, "no sea over the land beyond x = 64");
            assertFalse(minX == 0F && minZ == 0F, "not over the drawn column");
        }
    }

    @Test
    public void testNoSeaNoFarSea() {
        assertTrue(settle(world(ColumnGenerator.NO_SEA)).getMesh().isEmpty());
    }
}
