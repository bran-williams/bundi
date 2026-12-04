package com.branwilliams.cubes.utils;

import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.IsoSampler;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MaterialSampler;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import org.joml.Vector3f;
import org.joml.Vector3i;

/**
 * Intersects rays with the marching cubes surface exactly as it is rendered.
 * <br/><br/>
 * The ray walks the grid cell by cell (Amanatides and Woo's traversal). Each cell the surface passes through is
 * polygonized with {@link MarchingCubesPolygonizer}, the same code that builds the meshes, and the ray is tested
 * against its triangles. The hit is therefore on the visible surface, and with gradient normals its normal is the
 * same interpolated normal the shading uses.
 */
public final class MarchingCubesRaycaster {

    private static final float EPSILON = 1e-6F;

    private MarchingCubesRaycaster() {}

    /**
     * A ray's intersection with the surface.
     *
     * @param position The exact point on the surface.
     * @param normal The unit surface normal there, facing the ray's origin.
     * @param cell The grid cell containing the point.
     * @param distance The distance from the ray's origin.
     * @param material The material of the surface at the point (the nearest corner of the hit triangle), or 0 if no
     *                 material sampler was given.
     */
    public record Hit(Vector3f position, Vector3f normal, Vector3i cell, float distance, int material) {}

    /**
     * @param sampler The scalar field, sampled at integer grid coordinates.
     * @param cubeSize The size of a grid cell in world units.
     * @param isoLevel Values at or above this are solid.
     * @param origin The ray's origin in world units.
     * @param direction The ray's direction; it does not need to be normalized.
     * @param maxDistance How far along the ray to search, in world units.
     * @param normalMode Gradient for the interpolated normal used by smooth shading, flat for the triangle's normal.
     * @return The nearest hit, or null.
     * */
    public static Hit raycast(IsoSampler sampler, float cubeSize, float isoLevel, Vector3f origin,
                              Vector3f direction, float maxDistance, NormalMode normalMode) {
        return raycast(sampler, null, cubeSize, isoLevel, origin, direction, maxDistance, normalMode);
    }

    /**
     * Like {@link #raycast(IsoSampler, float, float, Vector3f, Vector3f, float, NormalMode)}, also reporting the
     * material at the hit.
     *
     * @param materials The material of solid points, or null.
     * */
    public static Hit raycast(IsoSampler sampler, MaterialSampler materials, float cubeSize, float isoLevel,
                              Vector3f origin, Vector3f direction, float maxDistance, NormalMode normalMode) {
        float length = direction.length();
        if (length < EPSILON) {
            return null;
        }
        Vector3f dir = new Vector3f(direction).div(length);

        // Start in the cell containing the origin, in grid coordinates.
        int x = (int) Math.floor(origin.x / cubeSize);
        int y = (int) Math.floor(origin.y / cubeSize);
        int z = (int) Math.floor(origin.z / cubeSize);
        int stepX = dir.x > 0 ? 1 : -1;
        int stepY = dir.y > 0 ? 1 : -1;
        int stepZ = dir.z > 0 ? 1 : -1;

        // Distance along the ray to cross one cell on each axis, and to reach the first cell boundary.
        float tDeltaX = Math.abs(dir.x) < EPSILON ? Float.POSITIVE_INFINITY : cubeSize / Math.abs(dir.x);
        float tDeltaY = Math.abs(dir.y) < EPSILON ? Float.POSITIVE_INFINITY : cubeSize / Math.abs(dir.y);
        float tDeltaZ = Math.abs(dir.z) < EPSILON ? Float.POSITIVE_INFINITY : cubeSize / Math.abs(dir.z);
        float tMaxX = boundaryDistance(origin.x, dir.x, x, stepX, cubeSize);
        float tMaxY = boundaryDistance(origin.y, dir.y, y, stepY, cubeSize);
        float tMaxZ = boundaryDistance(origin.z, dir.z, z, stepZ, cubeSize);

        MeshData cellMesh = new MeshData();
        float t = 0F;
        while (t <= maxDistance) {
            Hit hit = intersectCell(sampler, materials, cubeSize, isoLevel, origin, dir, maxDistance, normalMode,
                    x, y, z, cellMesh);
            // A cell's triangles lie inside it, so the first cell with a hit has the nearest hit.
            if (hit != null) {
                return hit;
            }

            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                x += stepX;
                t = tMaxX;
                tMaxX += tDeltaX;
            } else if (tMaxY < tMaxZ) {
                y += stepY;
                t = tMaxY;
                tMaxY += tDeltaY;
            } else {
                z += stepZ;
                t = tMaxZ;
                tMaxZ += tDeltaZ;
            }
        }
        return null;
    }

    private static float boundaryDistance(float origin, float direction, int cell, int step, float cubeSize) {
        if (Math.abs(direction) < EPSILON) {
            return Float.POSITIVE_INFINITY;
        }
        float boundary = (cell + (step > 0 ? 1 : 0)) * cubeSize;
        return (boundary - origin) / direction;
    }

    private static Hit intersectCell(IsoSampler sampler, MaterialSampler materials, float cubeSize,
                                     float isoLevel, Vector3f origin, Vector3f dir, float maxDistance,
                                     NormalMode normalMode, int x, int y, int z, MeshData cellMesh) {
        // Skip cells entirely inside or outside the solid before polygonizing.
        boolean anySolid = false;
        boolean anyEmpty = false;
        for (int c = 0; c < 8; c++) {
            boolean solid = sampler.sample(x + (c & 1), y + ((c >> 1) & 1), z + ((c >> 2) & 1)) >= isoLevel;
            anySolid |= solid;
            anyEmpty |= !solid;
        }
        if (!anySolid || !anyEmpty) {
            return null;
        }

        MarchingCubesPolygonizer.polygonize(sampler, materials, x, y, z, x + 1, y + 1, z + 1, cubeSize, isoLevel,
                normalMode, false, cellMesh);

        float nearest = Float.POSITIVE_INFINITY;
        int nearestTriangle = -1;
        float nearestU = 0F;
        float nearestV = 0F;
        float[] uv = new float[2];
        for (int triangle = 0; triangle < cellMesh.getTriangleCount(); triangle++) {
            float distance = intersectTriangle(cellMesh, triangle, origin, dir, uv);
            if (distance >= 0F && distance <= maxDistance && distance < nearest) {
                nearest = distance;
                nearestTriangle = triangle;
                nearestU = uv[0];
                nearestV = uv[1];
            }
        }
        if (nearestTriangle < 0) {
            return null;
        }

        Vector3f position = new Vector3f(dir).mul(nearest).add(origin);
        Vector3f normal = surfaceNormal(cellMesh, nearestTriangle, nearestU, nearestV);
        // Seen from inside the solid, report the side facing the viewer.
        if (normal.dot(dir) > 0F) {
            normal.negate();
        }
        int material = 0;
        if (materials != null) {
            // The corner with the largest barycentric weight is nearest to the hit.
            float w = 1F - nearestU - nearestV;
            int corner = w >= nearestU && w >= nearestV ? 0 : nearestU >= nearestV ? 1 : 2;
            material = cellMesh.vertexMaterial(cellMesh.triangleVertex(nearestTriangle, corner));
        }
        return new Hit(position, normal, new Vector3i(x, y, z), nearest, material);
    }

    /**
     * Moller-Trumbore ray-triangle intersection, accepting both sides of the triangle.
     *
     * @return The distance along the ray, or -1 if it misses. The barycentric coordinates of the hit are written to
     * {@code uv}.
     * */
    private static float intersectTriangle(MeshData mesh, int triangle, Vector3f origin, Vector3f dir, float[] uv) {
        int v0 = mesh.triangleVertex(triangle, 0);
        int v1 = mesh.triangleVertex(triangle, 1);
        int v2 = mesh.triangleVertex(triangle, 2);

        float e1x = mesh.position(v1, 0) - mesh.position(v0, 0);
        float e1y = mesh.position(v1, 1) - mesh.position(v0, 1);
        float e1z = mesh.position(v1, 2) - mesh.position(v0, 2);
        float e2x = mesh.position(v2, 0) - mesh.position(v0, 0);
        float e2y = mesh.position(v2, 1) - mesh.position(v0, 1);
        float e2z = mesh.position(v2, 2) - mesh.position(v0, 2);

        float px = dir.y * e2z - dir.z * e2y;
        float py = dir.z * e2x - dir.x * e2z;
        float pz = dir.x * e2y - dir.y * e2x;
        float determinant = e1x * px + e1y * py + e1z * pz;
        // Parallel to the triangle, or a degenerate triangle.
        if (Math.abs(determinant) < 1e-9F) {
            return -1F;
        }
        float inverse = 1F / determinant;

        float sx = origin.x - mesh.position(v0, 0);
        float sy = origin.y - mesh.position(v0, 1);
        float sz = origin.z - mesh.position(v0, 2);
        float u = (sx * px + sy * py + sz * pz) * inverse;
        if (u < 0F || u > 1F) {
            return -1F;
        }

        float qx = sy * e1z - sz * e1y;
        float qy = sz * e1x - sx * e1z;
        float qz = sx * e1y - sy * e1x;
        float v = (dir.x * qx + dir.y * qy + dir.z * qz) * inverse;
        if (v < 0F || u + v > 1F) {
            return -1F;
        }

        float distance = (e2x * qx + e2y * qy + e2z * qz) * inverse;
        uv[0] = u;
        uv[1] = v;
        return distance >= 0F ? distance : -1F;
    }

    /**
     * Interpolates the triangle's vertex normals at the barycentric coordinates (u, v).
     * */
    private static Vector3f surfaceNormal(MeshData mesh, int triangle, float u, float v) {
        int v0 = mesh.triangleVertex(triangle, 0);
        int v1 = mesh.triangleVertex(triangle, 1);
        int v2 = mesh.triangleVertex(triangle, 2);
        float w = 1F - u - v;
        Vector3f normal = new Vector3f(
                w * mesh.normal(v0, 0) + u * mesh.normal(v1, 0) + v * mesh.normal(v2, 0),
                w * mesh.normal(v0, 1) + u * mesh.normal(v1, 1) + v * mesh.normal(v2, 1),
                w * mesh.normal(v0, 2) + u * mesh.normal(v1, 2) + v * mesh.normal(v2, 2));
        return normal.lengthSquared() > 0F ? normal.normalize() : normal.set(0F, 1F, 0F);
    }
}
