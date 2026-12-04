package com.branwilliams.cubes.utils;

import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.IsoSampler;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class MarchingCubesPolygonizerTest {

    private static final float ISO_LEVEL = 0F;

    /** Solid inside a sphere: positive inside, negative outside. */
    private static IsoSampler sphere(float cx, float cy, float cz, float radius) {
        return (x, y, z) -> radius - (float) Math.sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy) + (z - cz) * (z - cz));
    }

    private static MeshData polygonizeSphere(NormalMode mode) {
        return MarchingCubesPolygonizer.polygonize(sphere(8F, 8F, 8F, 5F), 0, 0, 0, 16, 16, 16, 1F, ISO_LEVEL,
                mode, false, null);
    }

    private static float[] vertex(MeshData mesh, int triangle, int corner) {
        int v = mesh.triangleVertex(triangle, corner);
        return new float[] {mesh.position(v, 0), mesh.position(v, 1), mesh.position(v, 2)};
    }

    private static float[] faceNormal(MeshData mesh, int triangle) {
        float[] p0 = vertex(mesh, triangle, 0), p1 = vertex(mesh, triangle, 1), p2 = vertex(mesh, triangle, 2);
        float ux = p1[0] - p0[0], uy = p1[1] - p0[1], uz = p1[2] - p0[2];
        float vx = p2[0] - p0[0], vy = p2[1] - p0[1], vz = p2[2] - p0[2];
        return new float[] {uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx};
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    @Test
    public void testEmptyAndFullFieldsProduceNoTriangles() {
        MeshData empty = MarchingCubesPolygonizer.polygonize((x, y, z) -> -1F, 0, 0, 0, 4, 4, 4, 1F, ISO_LEVEL,
                NormalMode.GRADIENT, false, null);
        MeshData full = MarchingCubesPolygonizer.polygonize((x, y, z) -> 1F, 0, 0, 0, 4, 4, 4, 1F, ISO_LEVEL,
                NormalMode.GRADIENT, false, null);
        assertEquals(0, empty.getTriangleCount());
        assertEquals(0, full.getTriangleCount());
    }

    @Test
    public void testFacesWindCounterClockwiseFromOutside() {
        for (NormalMode mode : NormalMode.values()) {
            MeshData mesh = polygonizeSphere(mode);
            assertTrue(mesh.getTriangleCount() > 100, "expected a sphere to have triangles");
            int inward = 0;
            for (int t = 0; t < mesh.getTriangleCount(); t++) {
                float[] normal = faceNormal(mesh, t);
                float[] p0 = vertex(mesh, t, 0);
                float[] outward = {p0[0] - 8F, p0[1] - 8F, p0[2] - 8F};
                if (dot(normal, outward) < 0F) {
                    inward++;
                }
            }
            assertEquals(0, inward, mode + ": triangles facing into the solid");
        }
    }

    @Test
    public void testGradientNormalsPointOutward() {
        MeshData mesh = polygonizeSphere(NormalMode.GRADIENT);
        for (int v = 0; v < mesh.getVertexCount(); v++) {
            float[] normal = {mesh.normal(v, 0), mesh.normal(v, 1), mesh.normal(v, 2)};
            float[] outward = {mesh.position(v, 0) - 8F, mesh.position(v, 1) - 8F, mesh.position(v, 2) - 8F};
            float length = (float) Math.sqrt(dot(outward, outward));
            assertTrue(dot(normal, outward) / length > 0.95F, "normal should match the sphere's radial direction");
            assertEquals(1F, (float) Math.sqrt(dot(normal, normal)), 1e-4F);
        }
    }

    @Test
    public void testIndexedSphereIsWatertight() {
        MeshData mesh = polygonizeSphere(NormalMode.GRADIENT);
        assertTrue(mesh.isIndexed());
        // In a closed manifold every edge is shared by exactly two triangles, once in each direction.
        Map<Long, Integer> directedEdges = new HashMap<>();
        for (int t = 0; t < mesh.getTriangleCount(); t++) {
            for (int c = 0; c < 3; c++) {
                int a = mesh.triangleVertex(t, c);
                int b = mesh.triangleVertex(t, (c + 1) % 3);
                if (a == b) {
                    continue;
                }
                directedEdges.merge(((long) a << 32) | b, 1, Integer::sum);
            }
        }
        for (Map.Entry<Long, Integer> edge : directedEdges.entrySet()) {
            long a = edge.getKey() >>> 32;
            long b = edge.getKey() & 0xFFFFFFFFL;
            assertEquals(1, edge.getValue(), "directed edge used more than once");
            assertTrue(directedEdges.containsKey((b << 32) | a), "edge without an opposite: the mesh has a hole");
        }
    }

    @Test
    public void testChunksMeetWithoutGaps() {
        // Two halves of the same field, split at x = 8, must produce the same boundary vertices and normals.
        IsoSampler field = sphere(8F, 8F, 8F, 5F);
        MeshData left = MarchingCubesPolygonizer.polygonize(field, 0, 0, 0, 8, 16, 16, 1F, ISO_LEVEL,
                NormalMode.GRADIENT, false, null);
        MeshData right = MarchingCubesPolygonizer.polygonize(field, 8, 0, 0, 16, 16, 16, 1F, ISO_LEVEL,
                NormalMode.GRADIENT, false, null);

        // Compare unique positions: grid points exactly on the surface yield several vertices at one position.
        Map<String, float[]> leftBoundary = boundaryNormals(left, 8F);
        Map<String, float[]> rightBoundary = boundaryNormals(right, 8F);
        assertFalse(leftBoundary.isEmpty());
        assertEquals(leftBoundary.keySet(), rightBoundary.keySet(), "chunk boundaries do not line up");
        for (Map.Entry<String, float[]> entry : leftBoundary.entrySet()) {
            float[] other = rightBoundary.get(entry.getKey());
            for (int axis = 0; axis < 3; axis++) {
                assertEquals(entry.getValue()[axis], other[axis], 1e-5F, "normals differ across the boundary");
            }
        }
    }

    private static Map<String, float[]> boundaryNormals(MeshData mesh, float x) {
        Map<String, float[]> boundary = new HashMap<>();
        for (int v = 0; v < mesh.getVertexCount(); v++) {
            if (Math.abs(mesh.position(v, 0) - x) < 1e-5F) {
                boundary.put(key(mesh, v), new float[] {mesh.normal(v, 0), mesh.normal(v, 1), mesh.normal(v, 2)});
            }
        }
        return boundary;
    }

    private static String key(MeshData mesh, int v) {
        return String.format("%.4f,%.4f,%.4f", mesh.position(v, 0), mesh.position(v, 1), mesh.position(v, 2));
    }

    @Test
    public void testOutputIsReused() {
        MeshData first = polygonizeSphere(NormalMode.GRADIENT);
        int triangles = first.getTriangleCount();
        MeshData second = MarchingCubesPolygonizer.polygonize(sphere(8F, 8F, 8F, 5F), 0, 0, 0, 16, 16, 16, 1F,
                ISO_LEVEL, NormalMode.GRADIENT, false, first);
        assertSame(first, second);
        assertEquals(triangles, second.getTriangleCount());
    }
}
