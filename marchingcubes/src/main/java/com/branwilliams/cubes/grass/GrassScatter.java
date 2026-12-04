package com.branwilliams.cubes.grass;

import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Scatters grass clumps over a section's terrain mesh. Pure computation on arrays, so it runs on worker threads and in
 * tests without OpenGL.
 * <br/><br/>
 * Every triangle gets clumps in proportion to its area, then each clump is kept with the probability of grass at its
 * exact point: the grass density of the materials there (interpolated across the triangle), how upright the surface
 * is, and how much sky it sees. So grass thins out over material borders and up slopes, and doesn't grow in caves. Each
 * clump takes the kind of grass ({@link GrassPalette#pick}) of the material it grows from; the vertex shader grows
 * the clump's blades around it.
 * <br/><br/>
 * Placement is deterministic: each triangle's random numbers are seeded by where it is in the world, so rebuilding a
 * section after an edit only moves the grass on the triangles that changed.
 * <br/><br/>
 * Clumps gather in tufts, like real grass: the ground is split into jittered cells of {@link GrassSettings#TUFT_SIZE},
 * and the clumps of a cell share a direction and a height. A broader noise makes some meadows taller than others.
 * <br/><br/>
 * <b>Instance layout</b> ({@link #STRIDE} bytes per clump), all normalized:
 * <pre>
 *  0  ushort x 4  root position (within the patch's position range), rank
 *  8  ubyte x 4   facing (of a turn), height, width (each within the type's range), random
 * 12  ubyte x 4   baked light: sky, red, green, blue
 * 16  ubyte x 4   ground normal (octahedral x, y), material id (/ 255), random
 * </pre>
 */
public final class GrassScatter {

    /** Bytes per clump. */
    public static final int STRIDE = 20;

    /** Floats per clump while scattering. */
    private static final int FIELDS = 18;

    private static final int X = 0, Y = 1, Z = 2, FACING = 3, HEIGHT = 4, WIDTH = 5, RANK = 6, SKY = 7, NX = 11,
            NY = 12, NZ = 13, RANDOM = 14, RANDOM2 = 15, MATERIAL = 16, KIND = 17;

    /** Stored positions reach this many cells past the section on every side (meshes reach one below it). */
    private static final int POSITION_MARGIN = 2;

    private static final float USHORT_MAX = 65535F;

    private GrassScatter() {}

    /**
     * Says where grass can't grow even though the terrain would allow it, e.g. under water.
     */
    @FunctionalInterface
    public interface Blocker {
        /**
         * @param x A clump's root, section-local, in world units. Likewise y and z.
         * */
        boolean blocks(float x, float y, float z);
    }

    /**
     * @param mesh The section's mesh, positions section-local.
     * @param palette What grows on each material.
     * @param originX The grid coordinate of the section's first point, for world-space seeds. Likewise Y and Z.
     * @param cellsX The section's size in cells, for the tile layout and position range. Likewise Y and Z.
     * @param blocker Where grass can't grow, or null.
     * */
    public static GrassPatchData scatter(MeshData mesh, GrassPalette palette, int originX, int originY, int originZ,
                                         float cubeSize, int cellsX, int cellsY, int cellsZ, Blocker blocker) {
        float tileSize = GrassSettings.TILE_CELLS * cubeSize;
        int tilesX = Math.max(1, (cellsX + GrassSettings.TILE_CELLS - 1) / GrassSettings.TILE_CELLS);
        int tilesZ = Math.max(1, (cellsZ + GrassSettings.TILE_CELLS - 1) / GrassSettings.TILE_CELLS);
        float margin = POSITION_MARGIN * cubeSize;
        float[] positionMin = {-margin, -margin, -margin};
        float[] positionExtent = {cellsX * cubeSize + 2F * margin, cellsY * cubeSize + 2F * margin,
                cellsZ * cubeSize + 2F * margin};

        float worldX = originX * cubeSize, worldY = originY * cubeSize, worldZ = originZ * cubeSize;
        float[] clumps = new float[FIELDS * 1024];
        int count = 0;
        Random random = new Random();
        float[] density = new float[3];
        float[] sky = new float[3];
        int[] materials = new int[3];
        int[] corners = new int[3];

        for (int triangle = 0; triangle < mesh.getTriangleCount(); triangle++) {
            corners[0] = mesh.triangleVertex(triangle, 0);
            corners[1] = mesh.triangleVertex(triangle, 1);
            corners[2] = mesh.triangleVertex(triangle, 2);

            // Cheap rejections first: no grass material, or every corner too steep or too dark.
            float maxDensity = 0F;
            float maxUp = -1F;
            float maxSky = 0F;
            for (int c = 0; c < 3; c++) {
                int vertex = corners[c];
                materials[c] = mesh.vertexMaterial(vertex);
                density[c] = palette.densityOf(materials[c]);
                sky[c] = mesh.hasLight() ? mesh.light(vertex, 0) : 1F;
                maxDensity = Math.max(maxDensity, density[c]);
                maxUp = Math.max(maxUp, mesh.normal(vertex, 1));
                maxSky = Math.max(maxSky, sky[c]);
            }
            if (maxDensity <= 0F || maxUp <= GrassSettings.MIN_UPNESS || maxSky <= GrassSettings.MIN_SKY_LIGHT) {
                continue;
            }
            int v0 = corners[0], v1 = corners[1], v2 = corners[2];

            float ax = mesh.position(v0, 0), ay = mesh.position(v0, 1), az = mesh.position(v0, 2);
            float e1x = mesh.position(v1, 0) - ax, e1y = mesh.position(v1, 1) - ay, e1z = mesh.position(v1, 2) - az;
            float e2x = mesh.position(v2, 0) - ax, e2y = mesh.position(v2, 1) - ay, e2z = mesh.position(v2, 2) - az;
            float cx = e1y * e2z - e1z * e2y, cy = e1z * e2x - e1x * e2z, cz = e1x * e2y - e1y * e2x;
            float area = 0.5F * (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (area <= 0F) {
                continue;
            }

            // Seeded by where the triangle is, so the same triangle always grows the same grass.
            float centroidX = worldX + ax + (e1x + e2x) / 3F;
            float centroidY = worldY + ay + (e1y + e2y) / 3F;
            float centroidZ = worldZ + az + (e1z + e2z) / 3F;
            random.seed(hash(Math.round(centroidX * 64F), Math.round(centroidY * 64F),
                    Math.round(centroidZ * 64F)));

            float expected = area * GrassSettings.CLUMPS_PER_SQUARE_UNIT * maxDensity;
            int samples = (int) expected + (random.nextFloat() < expected - (int) expected ? 1 : 0);
            for (int sample = 0; sample < samples; sample++) {
                // Uniform over the triangle.
                float root = (float) Math.sqrt(random.nextFloat());
                float r2 = random.nextFloat();
                float b0 = 1F - root, b1 = root * (1F - r2), b2 = root * r2;
                float keep = random.nextFloat();

                float nx = b0 * mesh.normal(v0, 0) + b1 * mesh.normal(v1, 0) + b2 * mesh.normal(v2, 0);
                float ny = b0 * mesh.normal(v0, 1) + b1 * mesh.normal(v1, 1) + b2 * mesh.normal(v2, 1);
                float nz = b0 * mesh.normal(v0, 2) + b1 * mesh.normal(v1, 2) + b2 * mesh.normal(v2, 2);
                float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (length < 1e-6F) {
                    continue;
                }
                nx /= length;
                ny /= length;
                nz /= length;

                float upright = GrassSettings.smoothstep(GrassSettings.MIN_UPNESS, GrassSettings.FULL_UPNESS, ny);
                float skyLight = b0 * sky[0] + b1 * sky[1] + b2 * sky[2];
                float lit = GrassSettings.smoothstep(GrassSettings.MIN_SKY_LIGHT, GrassSettings.FULL_SKY_LIGHT,
                        skyLight);
                float chance = (b0 * density[0] + b1 * density[1] + b2 * density[2]) / maxDensity * upright * lit;
                if (keep >= chance) {
                    continue;
                }

                float x = ax + b1 * e1x + b2 * e2x;
                float y = ay + b1 * e1y + b2 * e2y;
                float z = az + b1 * e1z + b2 * e2z;

                // The clump grows what the material that contributes most here grows: by its own roll, or, as
                // often as the type clusters, by its patch's, so a patch tends to grow one kind. Either roll is
                // uniform, so the kinds keep their weights.
                float w0 = b0 * density[0], w1 = b1 * density[1], w2 = b2 * density[2];
                int material = w0 >= w1 && w0 >= w2 ? materials[0] : w1 >= w2 ? materials[1] : materials[2];
                float roll = random.nextFloat();
                if (random.nextFloat() < palette.clusteringOf(material)) {
                    roll = patchRoll(worldX + x, worldZ + z);
                }
                int kind = palette.pick(material, roll);
                if (kind < 0) {
                    continue;
                }
                if (blocker != null && blocker.blocks(x, y, z)) {
                    continue;
                }

                if ((count + 1) * FIELDS > clumps.length) {
                    clumps = Arrays.copyOf(clumps, clumps.length * 2);
                }
                int b = count * FIELDS;
                clumps[b + X] = x;
                clumps[b + Y] = y;
                clumps[b + Z] = z;
                shape(clumps, b, worldX + x, worldZ + z, upright, random);
                clumps[b + RANK] = quantize(random.nextFloat());
                clumps[b + SKY] = skyLight;
                for (int channel = 1; channel < 4; channel++) {
                    clumps[b + SKY + channel] = mesh.hasLight() ? b0 * mesh.light(v0, channel)
                            + b1 * mesh.light(v1, channel) + b2 * mesh.light(v2, channel) : 0F;
                }
                clumps[b + NX] = nx;
                clumps[b + NY] = ny;
                clumps[b + NZ] = nz;
                clumps[b + RANDOM] = random.nextFloat();
                clumps[b + RANDOM2] = random.nextFloat();
                clumps[b + MATERIAL] = material;
                clumps[b + KIND] = kind;
                count++;
            }
        }
        return pack(clumps, count, tilesX, tilesZ, tileSize, palette.kindCount(), positionMin, positionExtent);
    }

    /**
     * Gives a clump its facing, height and width (0..1 each, within its type's ranges): mostly from its tuft, partly
     * its own.
     * */
    private static void shape(float[] clumps, int b, float worldX, float worldZ, float upright, Random random) {
        // The nearest jittered tuft center among the 3 x 3 cells around the clump.
        float tuft = GrassSettings.TUFT_SIZE;
        int cellX = (int) Math.floor(worldX / tuft);
        int cellZ = (int) Math.floor(worldZ / tuft);
        long nearest = 0L;
        float nearestDistance = Float.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long cellHash = hash(cellX + dx, 0x5EED, cellZ + dz);
                float centerX = (cellX + dx + unit(cellHash, 0)) * tuft;
                float centerZ = (cellZ + dz + unit(cellHash, 1)) * tuft;
                float distance = (centerX - worldX) * (centerX - worldX) + (centerZ - worldZ) * (centerZ - worldZ);
                if (distance < nearestDistance) {
                    nearestDistance = distance;
                    nearest = cellHash;
                }
            }
        }
        float tuftFacing = unit(nearest, 2);
        float tuftHeight = unit(nearest, 3);
        // Clumps near a tuft's center stand tallest.
        float centered = 1F - Math.min(1F, (float) Math.sqrt(nearestDistance) / tuft);
        float meadow = valueNoise(worldX * 0.07F, worldZ * 0.07F);

        float facing = tuftFacing + (random.nextFloat() - 0.5F) * 0.35F;
        facing -= (float) Math.floor(facing);
        float height = 0.35F * random.nextFloat() + 0.25F * tuftHeight + 0.25F * meadow + 0.15F * centered;
        height *= 0.75F + 0.25F * upright;

        clumps[b + FACING] = facing;
        clumps[b + HEIGHT] = Math.max(0F, Math.min(1F, height));
        clumps[b + WIDTH] = random.nextFloat();
    }

    /**
     * @return The roll, in [0, 1), of the patch a point (world x, z) is in: the nearest of the jittered patch centers
     * of {@link GrassSettings#PATCH_SIZE} around it, so patches have irregular shapes.
     * */
    static float patchRoll(float worldX, float worldZ) {
        float size = GrassSettings.PATCH_SIZE;
        int cellX = (int) Math.floor(worldX / size);
        int cellZ = (int) Math.floor(worldZ / size);
        long nearest = 0L;
        float nearestDistance = Float.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long cellHash = hash(cellX + dx, 0x9A7C4, cellZ + dz);
                float centerX = (cellX + dx + unit(cellHash, 0)) * size;
                float centerZ = (cellZ + dz + unit(cellHash, 1)) * size;
                float distance = (centerX - worldX) * (centerX - worldX) + (centerZ - worldZ) * (centerZ - worldZ);
                if (distance < nearestDistance) {
                    nearestDistance = distance;
                    nearest = cellHash;
                }
            }
        }
        return unit(nearest, 4);
    }

    /**
     * Sorts the clumps into tiles and kinds, each by rank, and packs them into the instance layout.
     * */
    private static GrassPatchData pack(float[] clumps, int count, int tilesX, int tilesZ, float tileSize,
                                       int kindCount, float[] positionMin, float[] positionExtent) {
        int tiles = tilesX * tilesZ;
        int groups = tiles * kindCount;
        int[] groupOffsets = new int[groups];
        int[] groupCounts = new int[groups];
        float[] tileMinY = new float[tiles];
        float[] tileMaxY = new float[tiles];
        Arrays.fill(tileMinY, Float.MAX_VALUE);
        Arrays.fill(tileMaxY, -Float.MAX_VALUE);
        if (count == 0) {
            return new GrassPatchData(null, 0, tilesX, tilesZ, tileSize, kindCount, positionMin, positionExtent,
                    groupOffsets, groupCounts, tileMinY, tileMaxY, new float[0]);
        }

        // Sort keys: group, then rank, then the clump's index (which also makes the order stable).
        long[] keys = new long[count];
        for (int i = 0; i < count; i++) {
            int b = i * FIELDS;
            int tileX = Math.max(0, Math.min(tilesX - 1, (int) Math.floor(clumps[b + X] / tileSize)));
            int tileZ = Math.max(0, Math.min(tilesZ - 1, (int) Math.floor(clumps[b + Z] / tileSize)));
            int tile = tileX * tilesZ + tileZ;
            int group = tile * kindCount + (int) clumps[b + KIND];
            long rank = Math.round(clumps[b + RANK] * USHORT_MAX);
            keys[i] = ((long) group << 48) | (rank << 32) | i;
            groupCounts[group]++;
            tileMinY[tile] = Math.min(tileMinY[tile], clumps[b + Y]);
            tileMaxY[tile] = Math.max(tileMaxY[tile], clumps[b + Y]);
        }
        Arrays.sort(keys);
        for (int group = 1; group < groups; group++) {
            groupOffsets[group] = groupOffsets[group - 1] + groupCounts[group - 1];
        }

        ByteBuffer instances = ByteBuffer.allocateDirect(count * STRIDE).order(ByteOrder.nativeOrder());
        float[] ranks = new float[count];
        for (int i = 0; i < count; i++) {
            int b = (int) (keys[i] & 0xFFFFFFFFL) * FIELDS;
            for (int axis = 0; axis < 3; axis++) {
                instances.putShort(toUnsignedShort((clumps[b + X + axis] - positionMin[axis])
                        / positionExtent[axis]));
            }
            instances.putShort(toUnsignedShort(clumps[b + RANK]));
            instances.put(toUnsignedByte(clumps[b + FACING])).put(toUnsignedByte(clumps[b + HEIGHT]))
                    .put(toUnsignedByte(clumps[b + WIDTH])).put(toUnsignedByte(clumps[b + RANDOM]));
            for (int channel = 0; channel < 4; channel++) {
                instances.put(toUnsignedByte(clumps[b + SKY + channel]));
            }
            float[] octahedral = encodeOctahedral(clumps[b + NX], clumps[b + NY], clumps[b + NZ]);
            instances.put(toUnsignedByte(octahedral[0] * 0.5F + 0.5F))
                    .put(toUnsignedByte(octahedral[1] * 0.5F + 0.5F))
                    .put((byte) (int) clumps[b + MATERIAL])
                    .put(toUnsignedByte(clumps[b + RANDOM2]));
            ranks[i] = clumps[b + RANK];
        }
        instances.flip();
        return new GrassPatchData(instances, count, tilesX, tilesZ, tileSize, kindCount, positionMin, positionExtent,
                groupOffsets, groupCounts, tileMinY, tileMaxY, ranks);
    }

    /**
     * @return A unit vector folded onto an octahedron and flattened: two numbers in [-1, 1], y being the axis the
     * upper half is centered on. {@code decodeOctahedral} in grass.vert reverses it.
     * */
    static float[] encodeOctahedral(float x, float y, float z) {
        float sum = Math.abs(x) + Math.abs(y) + Math.abs(z);
        float u = x / sum, v = z / sum;
        if (y < 0F) {
            float fu = (1F - Math.abs(v)) * (u >= 0F ? 1F : -1F);
            float fv = (1F - Math.abs(u)) * (v >= 0F ? 1F : -1F);
            u = fu;
            v = fv;
        }
        return new float[] {u, v};
    }

    /**
     * @return The value as the shader will read it back from an unsigned short.
     * */
    private static float quantize(float value) {
        return Math.round(Math.max(0F, Math.min(1F, value)) * USHORT_MAX) / USHORT_MAX;
    }

    private static short toUnsignedShort(float value) {
        return (short) Math.round(Math.max(0F, Math.min(1F, value)) * USHORT_MAX);
    }

    private static byte toUnsignedByte(float value) {
        return (byte) Math.round(Math.max(0F, Math.min(1F, value)) * 255F);
    }

    // --- Hashing and noise

    static long hash(int x, int y, int z) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        return mix(h);
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 33)) * 0xFF51AFD7ED558CCDL;
        z = (z ^ (z >>> 33)) * 0xC4CEB9FE1A85EC53L;
        return z ^ (z >>> 33);
    }

    /**
     * @return One of several independent numbers in [0, 1) drawn from a hash.
     * */
    private static float unit(long hash, int index) {
        return (mix(hash + index * 0x9E3779B97F4A7C15L) >>> 40) * 0x1.0p-24F;
    }

    /**
     * @return Smooth value noise in [0, 1].
     * */
    static float valueNoise(float x, float z) {
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        float fx = x - ix, fz = z - iz;
        float ux = fx * fx * (3F - 2F * fx), uz = fz * fz * (3F - 2F * fz);
        float a = unit(hash(ix, 7, iz), 0), b = unit(hash(ix + 1, 7, iz), 0);
        float c = unit(hash(ix, 7, iz + 1), 0), d = unit(hash(ix + 1, 7, iz + 1), 0);
        return (a + (b - a) * ux) + ((c + (d - c) * ux) - (a + (b - a) * ux)) * uz;
    }

    /**
     * A small, fast generator (SplitMix64), reseeded per triangle.
     */
    private static final class Random {

        private long state;

        void seed(long seed) {
            state = seed;
        }

        float nextFloat() {
            state += 0x9E3779B97F4A7C15L;
            return (mix(state) >>> 40) * 0x1.0p-24F;
        }
    }
}
