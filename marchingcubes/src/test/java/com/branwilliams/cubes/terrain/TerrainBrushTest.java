package com.branwilliams.cubes.terrain;

import com.branwilliams.cubes.utils.MarchingCubesPolygonizer;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import com.branwilliams.cubes.world.WorldProperties;
import org.joml.Vector3f;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Brush edits on a small world, checked through the materials of the surface the mesher would produce.
 */
public class TerrainBrushTest {

    private static final int GRASS = 1;

    private static final int ROCK = 2;

    private static final TerrainMaterialRegistry REGISTRY = TerrainMaterialRegistry.fromJson(
            "[{\"id\": 1, \"name\": \"grass\", \"top\": {\"albedo\": \"g.png\"}},"
                    + " {\"id\": 2, \"name\": \"rock\", \"top\": {\"albedo\": \"r.png\"}, \"editStrength\": 0.35}]");

    /** Flat grass ground in one column of one section: solid below y = 8.3, grass in the top two cells, rock below. */
    private static MarchingCubeWorld flatWorld() {
        WorldProperties properties = new WorldProperties(1, new Vector3i(16, 16, 16), 1F, 0F);
        TerrainGenerator generator = new NoiseTerrainGenerator((x, y, z, iso) -> (8.3F - y) * 0.2F, 0F,
                new LayeredMaterialRule().layer(GRASS, 2).bottom(ROCK));
        MarchingCubeWorld world = new MarchingCubeWorld(properties, generator);
        world.loadColumn(0, 0);
        return world;
    }

    /**
     * @return The fraction of surface vertices within the radius of the point that have the material.
     * */
    private static float surfaceFraction(MarchingCubeWorld world, Vector3f point, float radius, int material) {
        MeshData mesh = MarchingCubesPolygonizer.polygonize(world::getDensity, world::getSolidMaterial, 0, 0, 0,
                15, 15, 15, 1F, world.getIsoLevel(), NormalMode.GRADIENT, false, null);
        int inside = 0;
        int matching = 0;
        for (int v = 0; v < mesh.getVertexCount(); v++) {
            Vector3f position = new Vector3f(mesh.position(v, 0), mesh.position(v, 1), mesh.position(v, 2));
            if (position.distance(point) < radius) {
                inside++;
                if (mesh.vertexMaterial(v) == material) {
                    matching++;
                }
            }
        }
        assertTrue(inside > 0, "no surface near " + point);
        return (float) matching / inside;
    }

    @Test
    public void testAddedTerrainShowsTheSelectedMaterialAtEveryStep() {
        MarchingCubeWorld world = flatWorld();
        Vector3f center = new Vector3f(8F, 8.3F, 8F);
        assertEquals(1F, surfaceFraction(world, center, 2F, GRASS), 0F);

        // Build rock up in small steps, as frames do. The surface under the brush's core must be rock after every
        // step, not only once whole new points have become solid.
        for (int step = 0; step < 12; step++) {
            TerrainBrush.sculpt(world, REGISTRY, center, 4F, true, 0.05F, ROCK);
            assertEquals(1F, surfaceFraction(world, center, 2F, ROCK), 0F, "after step " + step);
        }
    }

    @Test
    public void testPaintingCoversTheSurfaceUnderTheBrush() {
        MarchingCubeWorld world = flatWorld();
        Vector3f center = new Vector3f(8F, 8.3F, 8F);
        TerrainBrush.paint(world, center, 3F, ROCK);
        assertEquals(1F, surfaceFraction(world, center, 2F, ROCK), 0F);
        assertEquals(0F, surfaceFraction(world, new Vector3f(2F, 8.3F, 2F), 1.5F, ROCK), 0F, "outside the brush");
    }

    /**
     * @return The height of the surface over a grid column: where density crosses the iso level, from above.
     * */
    private static float surfaceHeight(MarchingCubeWorld world, int x, int z) {
        for (int y = 14; y >= 0; y--) {
            float below = world.getDensity(x, y, z), above = world.getDensity(x, y + 1, z);
            if (below >= world.getIsoLevel() && above < world.getIsoLevel()) {
                return y + (world.getIsoLevel() - below) / (above - below);
            }
        }
        return Float.NaN;
    }

    @Test
    public void testFlattenCutsAHillBackToThePlane() {
        MarchingCubeWorld world = flatWorld();
        Vector3f center = new Vector3f(8F, 8.3F, 8F);
        for (int step = 0; step < 20; step++) {
            TerrainBrush.sculpt(world, REGISTRY, center, 3F, true, 0.2F, GRASS);
        }
        assertTrue(surfaceHeight(world, 8, 8) > 9.3F, "a hill was raised: " + surfaceHeight(world, 8, 8));

        float gradient = TerrainBrush.densityGradient(world, new Vector3f(2F, 8.3F, 2F));
        assertEquals(0.2F, gradient, 0.01F, "the flat ground's density changes 0.2 per unit");
        for (int step = 0; step < 60; step++) {
            TerrainBrush.flatten(world, center, 4F, BrushShape.CYLINDER, center, new Vector3f(0F, 1F, 0F), gradient,
                    0.1F);
        }
        for (int x = 6; x <= 10; x++) {
            assertEquals(8.3F, surfaceHeight(world, x, 8), 0.1F, "x=" + x);
        }
    }

    @Test
    public void testFlattenFillsAHoleWithTheMaterialAround() {
        MarchingCubeWorld world = flatWorld();
        Vector3f center = new Vector3f(8F, 8.3F, 8F);
        for (int step = 0; step < 20; step++) {
            TerrainBrush.sculpt(world, REGISTRY, center, 3F, false, 0.2F, GRASS);
        }
        assertTrue(surfaceHeight(world, 8, 8) < 7.3F, "a hole was dug: " + surfaceHeight(world, 8, 8));
        for (int step = 0; step < 60; step++) {
            TerrainBrush.flatten(world, center, 4F, BrushShape.SPHERE, center, new Vector3f(0F, 1F, 0F), 0.2F, 0.1F);
        }
        assertEquals(8.3F, surfaceHeight(world, 8, 8), 0.1F);
        // Filled points are solid ground, not air with no material.
        for (int y = 5; y <= 8; y++) {
            assertTrue(world.isSolid(8, y, 8), "y=" + y);
            assertNotEquals(TerrainChunkData.AIR, world.getMaterial(8, y, 8), "y=" + y);
        }
    }

    @Test
    public void testSmoothingWearsDownASpike() {
        MarchingCubeWorld world = flatWorld();
        // A one-point spike sticking out of the ground.
        world.setDensity(8, 9, 8, 2F);
        world.setDensity(8, 10, 8, 1F);
        float spike = surfaceHeight(world, 8, 8);
        assertTrue(spike > 10F, "spike at " + spike);
        Vector3f center = new Vector3f(8F, 9F, 8F);
        for (int step = 0; step < 20; step++) {
            TerrainBrush.smooth(world, center, 3F, BrushShape.SPHERE, 0.2F);
        }
        float smoothed = surfaceHeight(world, 8, 8);
        assertTrue(smoothed < 9.3F, "worn down to " + smoothed);
        // Far from the brush, nothing changed.
        assertEquals(8.3F, surfaceHeight(world, 2, 2), 1e-3F);
    }

    @Test
    public void testShapesCoverWhatTheyShould() {
        float r = 4F;
        assertTrue(BrushShape.CUBE.falloff(0.9F * r, 0.9F * r, 0.9F * r, r) >= 0F, "cube corner");
        assertTrue(BrushShape.SPHERE.falloff(0.9F * r, 0.9F * r, 0.9F * r, r) < 0F, "outside the sphere");
        assertTrue(BrushShape.CYLINDER.falloff(0.6F * r, 0.95F * r, 0.6F * r, r) >= 0F, "cylinder rim");
        assertTrue(BrushShape.CYLINDER.falloff(0.8F * r, 0F, 0.8F * r, r) < 0F, "outside the cylinder");
        for (BrushShape shape : BrushShape.values()) {
            assertEquals(1F, shape.falloff(0F, 0F, 0F, r), 0F, shape + " center");
            assertTrue(shape.falloff(1.01F * r, 0F, 0F, r) < 0F, shape + " outside");
        }
        // Cubes and cylinders hold full strength through most of their volume.
        assertEquals(1F, BrushShape.CUBE.falloff(0.6F * r, 0.6F * r, 0.6F * r, r), 0F);
    }

    @Test
    public void testRemovingTerrainLeavesMaterialsAlone() {
        MarchingCubeWorld world = flatWorld();
        Vector3f center = new Vector3f(8F, 8.3F, 8F);
        TerrainBrush.sculpt(world, REGISTRY, center, 4F, false, 1F, ROCK);
        for (int y = 0; y < 16; y++) {
            int expected = y >= 7 ? GRASS : ROCK;
            assertEquals(expected, world.getMaterial(8, y, 8), "y=" + y);
        }
    }
}
