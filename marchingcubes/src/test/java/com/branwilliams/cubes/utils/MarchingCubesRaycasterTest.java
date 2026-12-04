package com.branwilliams.cubes.utils;

import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.IsoSampler;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import com.branwilliams.cubes.utils.MarchingCubesRaycaster.Hit;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class MarchingCubesRaycasterTest {

    private static final float ISO_LEVEL = 0F;

    /** Solid inside a sphere of radius 5 at (8, 8, 8). */
    private static final IsoSampler SPHERE = (x, y, z) ->
            5F - (float) Math.sqrt((x - 8F) * (x - 8F) + (y - 8F) * (y - 8F) + (z - 8F) * (z - 8F));

    /** Solid below a plane: y < 3.4. */
    private static final IsoSampler GROUND = (x, y, z) -> 3.4F - y;

    @Test
    public void testHitsTheSphereSurfaceWithARadialNormal() {
        Vector3f origin = new Vector3f(-10F, 8.3F, 7.6F);
        Hit hit = MarchingCubesRaycaster.raycast(SPHERE, 1F, ISO_LEVEL, origin, new Vector3f(1F, 0F, 0F), 100F,
                NormalMode.GRADIENT);
        assertNotNull(hit);

        // The polygonized sphere approximates the true one closely.
        float radius = hit.position().distance(8F, 8F, 8F);
        assertEquals(5F, radius, 0.15F);
        assertEquals(hit.position().distance(origin), hit.distance(), 1e-4F);

        Vector3f radial = new Vector3f(hit.position()).sub(8F, 8F, 8F).normalize();
        assertTrue(hit.normal().dot(radial) > 0.99F, "normal " + hit.normal() + " should be radial " + radial);
        assertEquals(1F, hit.normal().length(), 1e-4F);
        assertTrue(hit.normal().x < 0F, "the normal faces the ray's origin");
    }

    @Test
    public void testHitIsOnTheRenderedTriangles() {
        // The hit must lie on a triangle the mesh builder produces for its cell.
        Vector3f origin = new Vector3f(2F, 20F, 3F);
        Vector3f direction = new Vector3f(0.4F, -1F, 0.25F);
        Hit hit = MarchingCubesRaycaster.raycast(SPHERE, 1F, ISO_LEVEL, origin, direction, 100F,
                NormalMode.GRADIENT);
        assertNotNull(hit);

        MeshData mesh = MarchingCubesPolygonizer.polygonize(SPHERE, hit.cell().x, hit.cell().y, hit.cell().z,
                hit.cell().x + 1, hit.cell().y + 1, hit.cell().z + 1, 1F, ISO_LEVEL, NormalMode.GRADIENT, false,
                null);
        boolean onTriangle = false;
        for (int t = 0; t < mesh.getTriangleCount(); t++) {
            onTriangle |= distanceToPlane(mesh, t, hit.position()) < 1e-4F;
        }
        assertTrue(onTriangle);
    }

    @Test
    public void testFlatGroundNormalPointsUp() {
        for (NormalMode mode : NormalMode.values()) {
            Hit hit = MarchingCubesRaycaster.raycast(GROUND, 1F, ISO_LEVEL, new Vector3f(5.5F, 10F, 5.5F),
                    new Vector3f(0.3F, -1F, 0.2F), 100F, mode);
            assertNotNull(hit, mode.toString());
            assertEquals(3.4F, hit.position().y, 1e-4F, mode.toString());
            assertTrue(hit.normal().y > 0.9999F, mode + ": " + hit.normal());
        }
    }

    @Test
    public void testCubeSizeScalesTheHit() {
        Hit hit = MarchingCubesRaycaster.raycast(GROUND, 0.5F, ISO_LEVEL, new Vector3f(1F, 10F, 1F),
                new Vector3f(0F, -1F, 0F), 100F, NormalMode.GRADIENT);
        assertNotNull(hit);
        // The plane is at grid y = 3.4, so world y = 1.7.
        assertEquals(1.7F, hit.position().y, 1e-4F);
    }

    @Test
    public void testMissesAndRangeLimit() {
        assertNull(MarchingCubesRaycaster.raycast(SPHERE, 1F, ISO_LEVEL, new Vector3f(-10F, 8F, 8F),
                new Vector3f(-1F, 0F, 0F), 100F, NormalMode.GRADIENT), "pointing away");
        assertNull(MarchingCubesRaycaster.raycast(SPHERE, 1F, ISO_LEVEL, new Vector3f(-10F, 30F, 8F),
                new Vector3f(1F, 0F, 0F), 100F, NormalMode.GRADIENT), "passing above");
        assertNull(MarchingCubesRaycaster.raycast(SPHERE, 1F, ISO_LEVEL, new Vector3f(-10F, 8F, 8F),
                new Vector3f(1F, 0F, 0F), 10F, NormalMode.GRADIENT), "out of range");
        assertNull(MarchingCubesRaycaster.raycast(SPHERE, 1F, ISO_LEVEL, new Vector3f(-10F, 8F, 8F),
                new Vector3f(), 100F, NormalMode.GRADIENT), "no direction");
    }

    private static float distanceToPlane(MeshData mesh, int triangle, Vector3f point) {
        int a = mesh.triangleVertex(triangle, 0);
        int b = mesh.triangleVertex(triangle, 1);
        int c = mesh.triangleVertex(triangle, 2);
        Vector3f p0 = new Vector3f(mesh.position(a, 0), mesh.position(a, 1), mesh.position(a, 2));
        Vector3f p1 = new Vector3f(mesh.position(b, 0), mesh.position(b, 1), mesh.position(b, 2));
        Vector3f p2 = new Vector3f(mesh.position(c, 0), mesh.position(c, 1), mesh.position(c, 2));
        Vector3f normal = new Vector3f(p1).sub(p0).cross(new Vector3f(p2).sub(p0));
        if (normal.lengthSquared() < 1e-12F) {
            return Float.POSITIVE_INFINITY;
        }
        normal.normalize();
        float planeDistance = Math.abs(new Vector3f(point).sub(p0).dot(normal));
        // Also require the point to be inside the triangle (same side of all three edges).
        Vector3f e0 = new Vector3f(p1).sub(p0).cross(new Vector3f(point).sub(p0));
        Vector3f e1 = new Vector3f(p2).sub(p1).cross(new Vector3f(point).sub(p1));
        Vector3f e2 = new Vector3f(p0).sub(p2).cross(new Vector3f(point).sub(p2));
        boolean inside = e0.dot(normal) >= -1e-5F && e1.dot(normal) >= -1e-5F && e2.dot(normal) >= -1e-5F;
        return inside ? planeDistance : Float.POSITIVE_INFINITY;
    }
}
