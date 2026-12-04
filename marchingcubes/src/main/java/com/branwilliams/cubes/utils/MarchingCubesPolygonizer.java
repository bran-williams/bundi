package com.branwilliams.cubes.utils;

import com.branwilliams.bundi.engine.util.PackedLight;

import java.util.Arrays;

import static com.branwilliams.cubes.utils.MarchingCubeAlgorithm.EDGE_TABLE;
import static com.branwilliams.cubes.utils.MarchingCubeAlgorithm.TRI_TABLE;

/**
 * Turns a scalar field into triangles with the marching cubes algorithm. This is pure CPU code with no OpenGL, so it
 * can be tested directly.
 * <br/><br/>
 * Solid space is where the field is at or above the iso level. Triangles are wound counter-clockwise when seen from
 * empty space, so back-face culling hides their insides.
 * <br/><br/>
 * Grid points exactly at the iso level snap every edge that touches them to the point, which can produce several
 * vertices at the same position and degenerate triangles. They are harmless and render as nothing.
 * <br/><br/>
 * Normals are either flat (one per triangle) or computed from the field's gradient with central differences.
 * Gradient normals are smooth and continuous across chunk borders, because neighboring chunks sample the same field.
 * With gradient normals, vertices on the same cell edge are shared through an index buffer.
 * <br/><br/>
 * <b>Materials.</b> When a {@link MaterialSampler} is given, each vertex takes the material of the solid end of its
 * edge. Every vertex carries its triangle's three materials (ids) and a one-hot weight selecting its own; interpolated
 * across the triangle the weights become blend factors between the three materials. Triangles with a single material
 * share vertices as usual; triangles spanning materials get their own vertices.
 * <br/><br/>
 * <b>Light.</b> When a {@link LightSampler} is given, each vertex takes the packed light of the empty end of its
 * edge: the light of the air just in front of the surface. A shared vertex always comes from the same edge, so it
 * always gets the same light. Light is stored per vertex as (sky, red, green, blue), each scaled to 0..1.
 */
public final class MarchingCubesPolygonizer {

    /**
     * Samples the scalar field at integer grid coordinates.
     * */
    @FunctionalInterface
    public interface IsoSampler {
        float sample(int x, int y, int z);
    }

    /**
     * Samples the material id at integer grid coordinates. Only called for solid points.
     * */
    @FunctionalInterface
    public interface MaterialSampler {
        int material(int x, int y, int z);
    }

    /**
     * Samples the packed light (see {@link com.branwilliams.bundi.engine.util.PackedLight}) at integer grid
     * coordinates. Only called for empty points.
     * */
    @FunctionalInterface
    public interface LightSampler {
        int light(int x, int y, int z);
    }

    /**
     * Decides where the surface crosses a cell edge, overriding linear interpolation of the field, e.g. to put a
     * liquid's surface at its exact fill level.
     * */
    @FunctionalInterface
    public interface CrossingFunction {
        /**
         * @param ax The edge's first corner (grid coordinates). Likewise ay, az, and bx, by, bz for the second.
         * @param valueA The field at the first corner. Likewise valueB.
         * @return Where the surface crosses, 0 at the first corner and 1 at the second.
         * */
        float crossing(int ax, int ay, int az, int bx, int by, int bz, float valueA, float valueB, float isoLevel);
    }

    public enum NormalMode {
        /** One normal per triangle; faceted look, no vertex sharing. */
        FLAT,
        /** Normals from the field's gradient; smooth look, shared vertices. */
        GRADIENT
    }

    /**
     * Corner offsets of a cell, in the order the edge and triangle tables expect.
     * */
    private static final int[][] CORNERS = {
            {0, 0, 1}, {1, 0, 1}, {1, 0, 0}, {0, 0, 0},
            {0, 1, 1}, {1, 1, 1}, {1, 1, 0}, {0, 1, 0}
    };

    /**
     * The two corners each of the 12 cell edges connects.
     * */
    private static final int[][] EDGE_CORNERS = {
            {0, 1}, {1, 2}, {2, 3}, {3, 0},
            {4, 5}, {5, 6}, {6, 7}, {7, 4},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}
    };

    private static final float EPSILON = 0.00001F;

    private MarchingCubesPolygonizer() {}

    /**
     * Polygonizes without materials. See {@link #polygonize(IsoSampler, MaterialSampler, int, int, int, int, int, int,
     * float, float, NormalMode, boolean, MeshData)}.
     * */
    public static MeshData polygonize(IsoSampler sampler, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                                      float cubeSize, float isoLevel, NormalMode normalMode, boolean isoColors,
                                      MeshData output) {
        return polygonize(sampler, null, minX, minY, minZ, maxX, maxY, maxZ, cubeSize, isoLevel, normalMode,
                isoColors, output);
    }

    /**
     * Polygonizes without light. See {@link #polygonize(IsoSampler, MaterialSampler, LightSampler, int, int, int,
     * int, int, int, float, float, NormalMode, boolean, MeshData)}.
     * */
    public static MeshData polygonize(IsoSampler sampler, MaterialSampler materials, int minX, int minY, int minZ,
                                      int maxX, int maxY, int maxZ, float cubeSize, float isoLevel,
                                      NormalMode normalMode, boolean isoColors, MeshData output) {
        return polygonize(sampler, materials, null, minX, minY, minZ, maxX, maxY, maxZ, cubeSize, isoLevel,
                normalMode, isoColors, output);
    }

    /**
     * Polygonizes the cells in [min, max) along each axis. The sampler is read from min - 1 to max + 1, so gradients
     * at the region's edges see past it.
     *
     * @param sampler The scalar field.
     * @param materials The material of solid points, or null for a mesh without material attributes.
     * @param lights The light of empty points, or null for a mesh without light.
     * @param minX The first cell on the X axis (inclusive). Likewise for Y and Z.
     * @param maxX The last cell on the X axis (exclusive). Likewise for Y and Z.
     * @param cubeSize The size of a cell; vertex positions are grid coordinates times this.
     * @param isoLevel Values at or above this are solid.
     * @param normalMode How normals are computed.
     * @param isoColors True to add a debug color per vertex from the average field value of its cell.
     * @param output Reused output; it is cleared first. May be null.
     * @return The output mesh data, in grid coordinates scaled by cubeSize.
     * */
    public static MeshData polygonize(IsoSampler sampler, MaterialSampler materials, LightSampler lights, int minX,
                                      int minY, int minZ, int maxX, int maxY, int maxZ, float cubeSize,
                                      float isoLevel, NormalMode normalMode, boolean isoColors, MeshData output) {
        return polygonize(sampler, materials, lights, null, minX, minY, minZ, maxX, maxY, maxZ, cubeSize, isoLevel,
                normalMode, isoColors, output);
    }

    /**
     * Polygonizes with a custom placement of edge crossings (see {@link CrossingFunction}), e.g. for liquids.
     *
     * @param crossing Where the surface crosses each edge, or null for linear interpolation.
     * */
    public static MeshData polygonize(IsoSampler sampler, MaterialSampler materials, LightSampler lights,
                                      CrossingFunction crossing, int minX, int minY, int minZ, int maxX, int maxY,
                                      int maxZ, float cubeSize, float isoLevel, NormalMode normalMode,
                                      boolean isoColors, MeshData output) {
        MeshData mesh = output == null ? new MeshData() : output;
        mesh.clear(normalMode == NormalMode.GRADIENT, isoColors, materials != null, lights != null);

        // Cache the field once, padded by one sample on each side for gradients.
        int sx = maxX - minX + 3;
        int sy = maxY - minY + 3;
        int sz = maxZ - minZ + 3;
        float[] samples = new float[sx * sy * sz];
        for (int x = 0; x < sx; x++) {
            for (int y = 0; y < sy; y++) {
                for (int z = 0; z < sz; z++) {
                    samples[(x * sy + y) * sz + z] = sampler.sample(minX - 1 + x, minY - 1 + y, minZ - 1 + z);
                }
            }
        }
        Field field = new Field(samples, sx, sy, sz, minX - 1, minY - 1, minZ - 1);

        // Single-material vertices shared between cells are found by the cell edge they lie on.
        int px = maxX - minX + 1;
        int py = maxY - minY + 1;
        int pz = maxZ - minZ + 1;
        int[] edgeVertices = null;
        if (mesh.indexed) {
            edgeVertices = new int[px * py * pz * 3];
            Arrays.fill(edgeVertices, -1);
        }

        float[] cornerValues = new float[8];
        Cell cell = new Cell();

        for (int i = minX; i < maxX; i++) {
            for (int j = minY; j < maxY; j++) {
                for (int k = minZ; k < maxZ; k++) {
                    int cubeIndex = 0;
                    float cellAverage = 0F;
                    for (int c = 0; c < 8; c++) {
                        float value = field.get(i + CORNERS[c][0], j + CORNERS[c][1], k + CORNERS[c][2]);
                        cornerValues[c] = value;
                        cellAverage += value;
                        if (value < isoLevel) {
                            cubeIndex |= 1 << c;
                        }
                    }
                    if (EDGE_TABLE[cubeIndex] == 0) {
                        continue;
                    }
                    cellAverage /= 8F;

                    // Where the surface crosses each edge, its normal there, and the solid end's material.
                    for (int e = 0; e < 12; e++) {
                        if ((EDGE_TABLE[cubeIndex] & (1 << e)) == 0) {
                            continue;
                        }
                        int a = EDGE_CORNERS[e][0];
                        int b = EDGE_CORNERS[e][1];
                        int ax = i + CORNERS[a][0], ay = j + CORNERS[a][1], az = k + CORNERS[a][2];
                        int bx = i + CORNERS[b][0], by = j + CORNERS[b][1], bz = k + CORNERS[b][2];

                        float mu = crossing == null ? interpolationFactor(isoLevel, cornerValues[a], cornerValues[b])
                                : Math.max(0F, Math.min(1F, crossing.crossing(ax, ay, az, bx, by, bz,
                                cornerValues[a], cornerValues[b], isoLevel)));
                        cell.position[e][0] = (ax + mu * (bx - ax)) * cubeSize;
                        cell.position[e][1] = (ay + mu * (by - ay)) * cubeSize;
                        cell.position[e][2] = (az + mu * (bz - az)) * cubeSize;
                        if (mesh.indexed) {
                            // The surface's outward normal points down the gradient, from solid to empty space.
                            gradientNormal(field, ax, ay, az, bx, by, bz, mu, cell.normal[e]);
                            cell.edgeId[e] = edgeId(Math.min(ax, bx) - minX, Math.min(ay, by) - minY,
                                    Math.min(az, bz) - minZ, axis(ax, bx, ay, by), py, pz);
                        }
                        boolean aSolid = cornerValues[a] >= isoLevel;
                        if (materials != null) {
                            cell.material[e] = aSolid ? materials.material(ax, ay, az)
                                    : materials.material(bx, by, bz);
                        }
                        if (lights != null) {
                            cell.light[e] = aSolid ? lights.light(bx, by, bz) : lights.light(ax, ay, az);
                        }
                    }

                    for (int t = 0; TRI_TABLE[cubeIndex][t] != -1; t += 3) {
                        // With this corner layout the table winds triangles counter-clockwise as seen from empty
                        // space (OpenGL's front faces); see MarchingCubesPolygonizerTest.
                        int e0 = TRI_TABLE[cubeIndex][t];
                        int e1 = TRI_TABLE[cubeIndex][t + 1];
                        int e2 = TRI_TABLE[cubeIndex][t + 2];
                        if (mesh.indexed) {
                            addIndexedTriangle(mesh, cell, edgeVertices, e0, e1, e2, cellAverage);
                        } else {
                            addFlatTriangle(mesh, cell, e0, e1, e2, cellAverage);
                        }
                    }
                }
            }
        }
        return mesh;
    }

    private static void addIndexedTriangle(MeshData mesh, Cell cell, int[] edgeVertices, int e0, int e1, int e2,
                                           float cellAverage) {
        int m0 = cell.material[e0], m1 = cell.material[e1], m2 = cell.material[e2];
        if (!mesh.hasMaterials || (m0 == m1 && m1 == m2)) {
            mesh.addTriangle(sharedVertex(mesh, cell, edgeVertices, e0, cellAverage),
                    sharedVertex(mesh, cell, edgeVertices, e1, cellAverage),
                    sharedVertex(mesh, cell, edgeVertices, e2, cellAverage));
            return;
        }
        // Spans materials: unshared vertices, each selecting its own material among the triangle's three.
        int v0 = mesh.addVertex(cell.position[e0], cell.normal[e0], cellAverage, m0, m1, m2, 0, cell.light[e0]);
        int v1 = mesh.addVertex(cell.position[e1], cell.normal[e1], cellAverage, m0, m1, m2, 1, cell.light[e1]);
        int v2 = mesh.addVertex(cell.position[e2], cell.normal[e2], cellAverage, m0, m1, m2, 2, cell.light[e2]);
        mesh.addTriangle(v0, v1, v2);
    }

    private static int sharedVertex(MeshData mesh, Cell cell, int[] edgeVertices, int edge, float cellAverage) {
        int id = cell.edgeId[edge];
        if (edgeVertices[id] < 0) {
            int material = cell.material[edge];
            edgeVertices[id] = mesh.addVertex(cell.position[edge], cell.normal[edge], cellAverage, material,
                    material, material, 0, cell.light[edge]);
        }
        return edgeVertices[id];
    }

    private static void addFlatTriangle(MeshData mesh, Cell cell, int e0, int e1, int e2, float cellAverage) {
        float[] p0 = cell.position[e0], p1 = cell.position[e1], p2 = cell.position[e2];
        float ux = p1[0] - p0[0], uy = p1[1] - p0[1], uz = p1[2] - p0[2];
        float vx = p2[0] - p0[0], vy = p2[1] - p0[1], vz = p2[2] - p0[2];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        float[] normal = length < 1e-12F ? new float[] {0F, 1F, 0F}
                : new float[] {nx / length, ny / length, nz / length};
        int m0 = cell.material[e0], m1 = cell.material[e1], m2 = cell.material[e2];
        mesh.addVertex(p0, normal, cellAverage, m0, m1, m2, 0, cell.light[e0]);
        mesh.addVertex(p1, normal, cellAverage, m0, m1, m2, 1, cell.light[e1]);
        mesh.addVertex(p2, normal, cellAverage, m0, m1, m2, 2, cell.light[e2]);
    }

    private static int edgeId(int lowX, int lowY, int lowZ, int axis, int py, int pz) {
        return ((lowX * py + lowY) * pz + lowZ) * 3 + axis;
    }

    private static int axis(int ax, int bx, int ay, int by) {
        if (ax != bx) return 0;
        if (ay != by) return 1;
        return 2;
    }

    /**
     * @return Where between two corner values the iso level is crossed, 0 at the first corner and 1 at the second.
     * */
    static float interpolationFactor(float isoLevel, float value0, float value1) {
        if (Math.abs(isoLevel - value0) < EPSILON) return 0F;
        if (Math.abs(isoLevel - value1) < EPSILON) return 1F;
        if (Math.abs(value0 - value1) < EPSILON) return 0F;
        return (isoLevel - value0) / (value1 - value0);
    }

    private static void gradientNormal(Field field, int ax, int ay, int az, int bx, int by, int bz, float mu,
                                       float[] out) {
        float gx = lerp(field.gradientX(ax, ay, az), field.gradientX(bx, by, bz), mu);
        float gy = lerp(field.gradientY(ax, ay, az), field.gradientY(bx, by, bz), mu);
        float gz = lerp(field.gradientZ(ax, ay, az), field.gradientZ(bx, by, bz), mu);
        float length = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (length < 1e-12F) {
            out[0] = 0F; out[1] = 1F; out[2] = 0F;
        } else {
            out[0] = -gx / length; out[1] = -gy / length; out[2] = -gz / length;
        }
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /**
     * Per-edge results for the cell being polygonized.
     * */
    private static final class Cell {
        final float[][] position = new float[12][3];
        final float[][] normal = new float[12][3];
        final int[] edgeId = new int[12];
        final int[] material = new int[12];
        final int[] light = new int[12];
    }

    /**
     * A cached, padded block of field samples.
     * */
    private record Field(float[] samples, int sx, int sy, int sz, int originX, int originY, int originZ) {

        float get(int x, int y, int z) {
            return samples[((x - originX) * sy + (y - originY)) * sz + (z - originZ)];
        }

        float gradientX(int x, int y, int z) {
            return (get(x + 1, y, z) - get(x - 1, y, z)) * 0.5F;
        }

        float gradientY(int x, int y, int z) {
            return (get(x, y + 1, z) - get(x, y - 1, z)) * 0.5F;
        }

        float gradientZ(int x, int y, int z) {
            return (get(x, y, z + 1) - get(x, y, z - 1)) * 0.5F;
        }
    }

    /**
     * Growable vertex and index arrays, reused between rebuilds to avoid allocation.
     * */
    public static final class MeshData {

        private float[] positions = new float[3 * 1024];

        private float[] normals = new float[3 * 1024];

        private float[] colors = new float[4 * 1024];

        private float[] materialIds = new float[3 * 1024];

        private float[] materialWeights = new float[3 * 1024];

        private float[] lights = new float[4 * 1024];

        private int[] indices = new int[1024];

        private int vertexCount;

        private int indexCount;

        private boolean indexed;

        private boolean hasColors;

        private boolean hasMaterials;

        private boolean hasLight;

        private void clear(boolean indexed, boolean hasColors, boolean hasMaterials, boolean hasLight) {
            this.vertexCount = 0;
            this.indexCount = 0;
            this.indexed = indexed;
            this.hasColors = hasColors;
            this.hasMaterials = hasMaterials;
            this.hasLight = hasLight;
        }

        /**
         * @param ownSlot Which of the three materials (0, 1 or 2) is this vertex's own; its weight is 1.
         * */
        private int addVertex(float[] position, float[] normal, float isoValue, int material0, int material1,
                              int material2, int ownSlot, int light) {
            ensureVertexCapacity(vertexCount + 1);
            int v3 = vertexCount * 3;
            System.arraycopy(position, 0, positions, v3, 3);
            System.arraycopy(normal, 0, normals, v3, 3);
            if (hasColors) {
                setIsoColor(vertexCount, isoValue);
            }
            if (hasMaterials) {
                materialIds[v3] = material0;
                materialIds[v3 + 1] = material1;
                materialIds[v3 + 2] = material2;
                materialWeights[v3] = ownSlot == 0 ? 1F : 0F;
                materialWeights[v3 + 1] = ownSlot == 1 ? 1F : 0F;
                materialWeights[v3 + 2] = ownSlot == 2 ? 1F : 0F;
            }
            if (hasLight) {
                int v4 = vertexCount * 4;
                lights[v4] = PackedLight.sky(light) / (float) PackedLight.MAX;
                lights[v4 + 1] = PackedLight.red(light) / (float) PackedLight.MAX;
                lights[v4 + 2] = PackedLight.green(light) / (float) PackedLight.MAX;
                lights[v4 + 3] = PackedLight.blue(light) / (float) PackedLight.MAX;
            }
            return vertexCount++;
        }

        private void addTriangle(int v0, int v1, int v2) {
            if (indexCount + 3 > indices.length) {
                indices = Arrays.copyOf(indices, indices.length * 2);
            }
            indices[indexCount++] = v0;
            indices[indexCount++] = v1;
            indices[indexCount++] = v2;
        }

        private void setIsoColor(int vertex, float isoValue) {
            float t = Math.max(0F, Math.min(1F, isoValue));
            colors[vertex * 4] = 1F - t;
            colors[vertex * 4 + 1] = t;
            colors[vertex * 4 + 2] = 0F;
            colors[vertex * 4 + 3] = 1F;
        }

        private void ensureVertexCapacity(int count) {
            if (count * 3 > positions.length) {
                int capacity = Math.max(count, vertexCount * 2);
                positions = Arrays.copyOf(positions, capacity * 3);
                normals = Arrays.copyOf(normals, capacity * 3);
                colors = Arrays.copyOf(colors, capacity * 4);
                materialIds = Arrays.copyOf(materialIds, capacity * 3);
                materialWeights = Arrays.copyOf(materialWeights, capacity * 3);
                lights = Arrays.copyOf(lights, capacity * 4);
            }
        }

        public int getVertexCount() {
            return vertexCount;
        }

        public int getIndexCount() {
            return indexCount;
        }

        /**
         * @return True if the mesh uses an index buffer (gradient normals); false for flat triangles.
         * */
        public boolean isIndexed() {
            return indexed;
        }

        public boolean hasColors() {
            return hasColors;
        }

        public boolean hasMaterials() {
            return hasMaterials;
        }

        public boolean hasLight() {
            return hasLight;
        }

        /**
         * @return The number of triangles.
         * */
        public int getTriangleCount() {
            return indexed ? indexCount / 3 : vertexCount / 3;
        }

        public float[] copyPositions() {
            return Arrays.copyOf(positions, vertexCount * 3);
        }

        public float[] copyNormals() {
            return Arrays.copyOf(normals, vertexCount * 3);
        }

        public float[] copyColors() {
            return Arrays.copyOf(colors, vertexCount * 4);
        }

        public float[] copyMaterialIds() {
            return Arrays.copyOf(materialIds, vertexCount * 3);
        }

        public float[] copyMaterialWeights() {
            return Arrays.copyOf(materialWeights, vertexCount * 3);
        }

        /**
         * @return Per vertex: sky, red, green and blue light, each 0..1.
         * */
        public float[] copyLights() {
            return Arrays.copyOf(lights, vertexCount * 4);
        }

        /**
         * @return One channel of a vertex's light, 0..1, in PackedLight channel order (sky, red, green, blue).
         * */
        public float light(int vertex, int channel) {
            return lights[vertex * 4 + channel];
        }

        public int[] copyIndices() {
            return Arrays.copyOf(indices, indexCount);
        }

        /**
         * @return The vertex index of a triangle corner, for indexed and flat meshes alike.
         * */
        public int triangleVertex(int triangle, int corner) {
            return indexed ? indices[triangle * 3 + corner] : triangle * 3 + corner;
        }

        public float position(int vertex, int axis) {
            return positions[vertex * 3 + axis];
        }

        public float normal(int vertex, int axis) {
            return normals[vertex * 3 + axis];
        }

        /**
         * @return One of the vertex's three material ids (slot 0, 1 or 2).
         * */
        public int materialId(int vertex, int slot) {
            return (int) materialIds[vertex * 3 + slot];
        }

        public float materialWeight(int vertex, int slot) {
            return materialWeights[vertex * 3 + slot];
        }

        /**
         * @return The material of the solid point the vertex came from.
         * */
        public int vertexMaterial(int vertex) {
            for (int slot = 0; slot < 3; slot++) {
                if (materialWeights[vertex * 3 + slot] > 0.5F) {
                    return materialId(vertex, slot);
                }
            }
            return materialId(vertex, 0);
        }
    }
}
