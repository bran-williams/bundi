package com.branwilliams.cubes.world;

import com.branwilliams.cubes.terrain.LayeredMaterialRule;
import com.branwilliams.cubes.terrain.NoiseTerrainGenerator;
import com.branwilliams.cubes.water.WaterMeshData;
import com.branwilliams.cubes.water.WaterMesher;
import com.branwilliams.cubes.water.WaterSimulation;
import com.branwilliams.cubes.water.WorldWaterAccess;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Waterfalls: a lake runs over its lip and down into a shaft with water drawn all the way, a free curtain is one
 * flat ribbon, and how far its water has fallen carries on from one section into the next.
 */
public class WaterfallMeshTest {

    /** Distance outside a box (negative inside it): solid outside, so carving with it is a minimum. */
    private static float box(float x, float y, float z, float x0, float x1, float y0, float y1, float z0, float z1) {
        float dx = Math.abs(x - (x0 + x1) / 2) - (x1 - x0) / 2;
        float dy = Math.abs(y - (y0 + y1) / 2) - (y1 - y0) / 2;
        float dz = Math.abs(z - (z0 + z1) / 2) - (z1 - z0) / 2;
        float outside = (float) Math.sqrt(sq(Math.max(dx, 0F)) + sq(Math.max(dy, 0F)) + sq(Math.max(dz, 0F)));
        return outside + Math.min(0F, Math.max(dx, Math.max(dy, dz)));
    }

    private static float sq(float value) {
        return value * value;
    }

    /**
     * Ground at y = 20.5, with a lake basin (x 2-7, floor 13.5) and a shaft (x 9-12, z 3-12, floor 2.5) beside it,
     * joined by a lip (z 5-10) whose floor is at 17.5. The lake is filled to y = 19 and spills over the lip.
     * */
    private static MarchingCubeWorld lakeAndShaft() {
        MarchingCubeWorld world = new MarchingCubeWorld(new WorldProperties(2, new Vector3i(16), 1F, 0F),
                new NoiseTerrainGenerator((x, y, z, iso) -> {
                    float density = (20.5F - y) * 0.5F;
                    density = Math.min(density, box(x, y, z, 1.5F, 7.5F, 13.5F, 40F, 1.5F, 13.5F));
                    density = Math.min(density, box(x, y, z, 8.5F, 12.5F, 2.5F, 40F, 2.5F, 12.5F));
                    return Math.min(density, box(x, y, z, 7F, 9F, 17.5F, 40F, 4.5F, 10.5F));
                }, 0F, new LayeredMaterialRule().layer(1, 2).bottom(2)));
        world.setWater(new WaterSimulation(new WorldWaterAccess(world)));
        world.loadArea(0, 0, 1);
        for (int x = 2; x <= 7; x++) {
            for (int z = 2; z <= 13; z++) {
                for (int y = 14; y <= 19; y++) {
                    if (world.isWaterOpen(x, y, z)) {
                        world.getWater().pour(x, y, z, WATER_FULL);
                    }
                }
            }
        }
        // Kept flowing: a little poured in at the far side of the lake each tick.
        for (int tick = 0; tick < 120; tick++) {
            for (int z = 2; z <= 13; z++) {
                world.getWater().pour(2, 19, z, WATER_FULL / 3);
            }
            world.getWater().tick();
        }
        return world;
    }

    private static WaterMeshData mesh(MarchingCubeWorld world, int sectionY) {
        return new WaterMesher().build(SectionField.capture(world, world.getSection(0, sectionY, 0)));
    }

    @Test
    public void testALakeRunsOverItsLipIntoTheFall() {
        MarchingCubeWorld world = lakeAndShaft();
        // The upper section (y 16-31) holds the lake, the lip and the top of the fall; the lower one the rest.
        List<float[]> water = vertices(mesh(world, 1), 16);
        water.addAll(vertices(mesh(world, 0), 0));
        // Across the middle of the lip (away from its ends, where water gathers), at each z on the grid.
        for (int z = 6; z <= 9; z++) {
            final int row = z;
            List<float[]> slice = water.stream().filter(p -> Math.abs(p[2] - row) < 0.5F).toList();
            float lakeY = (float) slice.stream().filter(p -> p[0] >= 5F && p[0] <= 6F).mapToDouble(p -> p[1]).max()
                    .orElseThrow(() -> new AssertionError("the lake is drawn at z " + row));
            // Over the lip (x 7.5 to 9, its floor at 17.5; vertices lie a cell apart on flat ground): water all the way
            // across, and none standing above the lake.
            for (int x = 7; x < 9; x++) {
                final int from = x;
                assertTrue(slice.stream().anyMatch(p -> p[0] >= from && p[0] < from + 1 && p[1] > 16.9F),
                        "water runs over the lip at x " + from + ", z " + row);
            }
            assertTrue(slice.stream().filter(p -> p[0] >= 7.5F && p[0] <= 9.5F && p[1] > 17F)
                    .allMatch(p -> p[1] <= lakeY + 0.05F), "nothing over the lip stands above the lake at z " + row);
            // Down the shaft's wall (x 8.5) to the pool at its bottom: water at every height, in front of the wall.
            for (int y = 5; y < 17; y++) {
                final int from = y;
                assertTrue(slice.stream().anyMatch(p -> p[1] >= from && p[1] < from + 1 && p[0] > 8.5F
                        && p[0] < 10F), "the fall is drawn at y " + from + ", z " + row);
            }
        }
    }

    @Test
    public void testHowFarWaterHasFallenCarriesAcrossSections() {
        MarchingCubeWorld world = lakeAndShaft();
        WaterMeshData upper = mesh(world, 1), lower = mesh(world, 0);
        // The fall crosses y = 16, the border: both sections' vertices there agree on how far it has fallen.
        float fromUpper = fallenAt(upper, 16, 16F), fromLower = fallenAt(lower, 0, 16F);
        assertTrue(fromUpper > 1F, "it has fallen a way by the border: " + fromUpper);
        assertEquals(fromUpper, fromLower, 0.5F, "the lower section carries on from the upper one");
        // And further down, it has fallen further.
        assertTrue(fallenAt(lower, 0, 8F) > fromLower + 6F);
    }

    /** How far the fall's water has fallen around a height (world y), averaged over its vertices in front of the wall. */
    private static float fallenAt(WaterMeshData mesh, int offsetY, float y) {
        double sum = 0;
        int count = 0;
        for (int v = 0; v < mesh.vertexCount(); v++) {
            float x = mesh.positions()[v * 3], vy = mesh.positions()[v * 3 + 1] + offsetY;
            float z = mesh.positions()[v * 3 + 2];
            float fallen = mesh.streams()[v * 4];
            if (x > 8.5F && x < 10F && z > 6F && z < 9F && Math.abs(vy - y) <= 0.5F && fallen > 0F) {
                sum += fallen;
                count++;
            }
        }
        assertTrue(count > 0, "vertices on the fall at y " + y);
        return (float) (sum / count);
    }

    /** A mesh's vertex positions in world coordinates (the section's y offset added). */
    private static List<float[]> vertices(WaterMeshData mesh, int offsetY) {
        List<float[]> out = new ArrayList<>();
        for (int v = 0; v < mesh.vertexCount(); v++) {
            out.add(new float[]{mesh.positions()[v * 3], mesh.positions()[v * 3 + 1] + offsetY,
                    mesh.positions()[v * 3 + 2]});
        }
        return out;
    }

    @Test
    public void testAFreeCurtainIsOneFlatRibbon() {
        // Flat ground at 9.5. A curtain falling in the open along z (4 to 11) at x = 8, alternating a tenth and four
        // tenths of a cell per point: drawn as one flat ribbon through its points, the same across, not as columns.
        MarchingCubeWorld world = new MarchingCubeWorld(new WorldProperties(2, new Vector3i(16), 1F, 0F),
                new NoiseTerrainGenerator((x, y, z, iso) -> (9.5F - y) * 0.5F, 0F,
                        new LayeredMaterialRule().layer(1, 2).bottom(2)));
        world.setWater(new WaterSimulation(new WorldWaterAccess(world)));
        world.loadArea(0, 0, 1);
        for (int z = 4; z <= 11; z++) {
            for (int y = 12; y <= 22; y++) {
                world.setWater(8, y, z, z % 2 == 0 ? WATER_FULL / 10 : WATER_FULL * 4 / 10);
            }
        }
        WaterMeshData mesh = mesh(world, 0);
        List<float[]> curtain = new ArrayList<>();
        for (float[] p : vertices(mesh, 0)) {
            if (p[1] > 12F && p[1] < 16F) {
                curtain.add(p);
            }
        }
        assertFalse(curtain.isEmpty(), "the curtain is drawn");
        for (float[] p : curtain) {
            assertEquals(8F, p[0], 0.01F, "the curtain is flat, through its points: a vertex at x " + p[0]);
        }
        // Across its whole width at every height (its ends taper beyond its last points).
        for (float y = 12.5F; y <= 15.5F; y += 1F) {
            final float at = y;
            float from = (float) curtain.stream().filter(p -> Math.abs(p[1] - at) < 0.01F).mapToDouble(p -> p[2])
                    .min().orElse(99), to = (float) curtain.stream().filter(p -> Math.abs(p[1] - at) < 0.01F)
                    .mapToDouble(p -> p[2]).max().orElse(-99);
            assertTrue(from <= 4F && to >= 11F, "the curtain spans z 4 to 11 at y " + at + ": " + from + " to " + to);
        }
    }
}
