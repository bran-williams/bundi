package com.branwilliams.cubes.grass;

import com.branwilliams.bundi.engine.util.PackedLight;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.IsoSampler;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Grass placement on polygonized terrain: where it grows, how much, and how the patch is laid out for drawing.
 */
public class GrassScatterTest {

    private static final int GRASS = 1;

    private static final int ROCK = 2;

    private static final int SIZE = 16;

    /** Grass grows fully on grass, not at all on rock. */
    private static final float[] DENSITIES = new float[8];

    static {
        DENSITIES[GRASS] = 1F;
    }

    private static final GrassPalette PALETTE = GrassPalette.single(DENSITIES);

    private static final MarchingCubesPolygonizer.LightSampler OPEN_SKY = (x, y, z) -> PackedLight.pack(15, 0, 0, 0);

    /** Flat ground at y = 8.3. */
    private static final IsoSampler FLAT = (x, y, z) -> (8.3F - y) * 0.5F;

    private static MeshData mesh(IsoSampler density, int material, MarchingCubesPolygonizer.LightSampler light) {
        return MarchingCubesPolygonizer.polygonize(density, (x, y, z) -> material, light, 0, 0, 0, SIZE, SIZE, SIZE,
                1F, 0F, NormalMode.GRADIENT, false, null);
    }

    private static GrassPatchData scatter(MeshData mesh) {
        return GrassScatter.scatter(mesh, PALETTE, 0, 0, 0, 1F, SIZE, SIZE, SIZE, null);
    }

    /**
     * @return A clump's root coordinate on an axis, decoded as the shader does.
     * */
    private static float position(GrassPatchData patch, int clump, int axis) {
        ByteBuffer instances = patch.instances().order(ByteOrder.nativeOrder());
        int stored = instances.getShort(clump * GrassScatter.STRIDE + axis * 2) & 0xFFFF;
        return patch.positionMin()[axis] + stored / 65535F * patch.positionExtent()[axis];
    }

    @Test
    public void testFlatGrassGetsTheFullDensity() {
        GrassPatchData patch = scatter(mesh(FLAT, GRASS, OPEN_SKY));
        float expected = SIZE * SIZE * GrassSettings.CLUMPS_PER_SQUARE_UNIT;
        assertEquals(expected, patch.clumpCount(), expected * 0.1F);
        // Every root lies on the surface, within the stored precision.
        for (int clump = 0; clump < patch.clumpCount(); clump++) {
            assertEquals(8.3F, position(patch, clump, 1), 0.01F);
        }
    }

    @Test
    public void testNoGrassOnRockSteepSlopesOrInTheDark() {
        assertTrue(scatter(mesh(FLAT, ROCK, OPEN_SKY)).isEmpty(), "rock");
        assertTrue(scatter(mesh(FLAT, GRASS, (x, y, z) -> 0)).isEmpty(), "no sky light");
        // A wall at x = 8.3: the surface faces sideways.
        assertTrue(scatter(mesh((x, y, z) -> (8.3F - x) * 0.5F, GRASS, OPEN_SKY)).isEmpty(), "wall");
        // A 45 degree slope (normal y 0.71, between MIN_UPNESS and FULL_UPNESS) grows thinner than flat ground per
        // unit of area, but still grows.
        GrassPatchData slope = scatter(mesh((x, y, z) -> (8.3F + (x - 8F) - y) * 0.5F, GRASS, OPEN_SKY));
        float fullOnSlope = SIZE * SIZE * (float) Math.sqrt(2.0) * GrassSettings.CLUMPS_PER_SQUARE_UNIT;
        assertTrue(slope.clumpCount() < fullOnSlope * 0.85F, "slope " + slope.clumpCount());
        assertTrue(slope.clumpCount() > fullOnSlope * 0.3F, "slope " + slope.clumpCount());
    }

    @Test
    public void testBlockerKeepsGrassAway() {
        GrassPatchData patch = GrassScatter.scatter(mesh(FLAT, GRASS, OPEN_SKY), PALETTE, 0, 0, 0, 1F, SIZE, SIZE,
                SIZE, (x, y, z) -> x < 8F);
        assertTrue(patch.clumpCount() > 0);
        for (int clump = 0; clump < patch.clumpCount(); clump++) {
            assertTrue(position(patch, clump, 0) >= 7.999F);
        }
    }

    @Test
    public void testPlacementIsDeterministic() {
        GrassPatchData a = scatter(mesh(FLAT, GRASS, OPEN_SKY));
        GrassPatchData b = scatter(mesh(FLAT, GRASS, OPEN_SKY));
        assertEquals(a.clumpCount(), b.clumpCount());
        assertEquals(a.instances(), b.instances());
    }

    @Test
    public void testClumpsCarryTheirMaterialAndGroundNormal() {
        GrassPatchData patch = scatter(mesh(FLAT, GRASS, OPEN_SKY));
        ByteBuffer instances = patch.instances().order(ByteOrder.nativeOrder());
        for (int clump = 0; clump < patch.clumpCount(); clump++) {
            int base = clump * GrassScatter.STRIDE;
            assertEquals(GRASS, instances.get(base + 18) & 0xFF);
            // Flat ground: the normal is straight up, the middle of the octahedral square.
            assertEquals(127.5F, instances.get(base + 16) & 0xFF, 1F);
            assertEquals(127.5F, instances.get(base + 17) & 0xFF, 1F);
        }
    }

    @Test
    public void testOctahedralNormalsRoundTrip() {
        float[][] normals = {{0, 1, 0}, {0.6F, 0.8F, 0}, {-0.48F, 0.6F, 0.64F}, {0, -1, 0}, {0.6F, -0.8F, 0F}};
        for (float[] n : normals) {
            float[] e = GrassScatter.encodeOctahedral(n[0], n[1], n[2]);
            // decodeOctahedral in grass.vert.
            float x = e[0], z = e[1], y = 1F - Math.abs(x) - Math.abs(z);
            if (y < 0F) {
                float fx = (1F - Math.abs(z)) * (x >= 0F ? 1F : -1F);
                float fz = (1F - Math.abs(x)) * (z >= 0F ? 1F : -1F);
                x = fx;
                z = fz;
            }
            float length = (float) Math.sqrt(x * x + y * y + z * z);
            assertEquals(n[0], x / length, 1e-4F);
            assertEquals(n[1], y / length, 1e-4F);
            assertEquals(n[2], z / length, 1e-4F);
        }
    }

    @Test
    public void testKindsAreGroupedWithinTiles() {
        // Two kinds on grass, half and half.
        int[][] kinds = new int[8][];
        float[][] weights = new float[8][];
        kinds[GRASS] = new int[] {0, 1};
        weights[GRASS] = new float[] {0.5F, 1F};
        GrassPalette palette = new GrassPalette(DENSITIES, kinds, weights, 2);
        GrassPatchData patch = GrassScatter.scatter(mesh(FLAT, GRASS, OPEN_SKY), palette, 0, 0, 0, 1F, SIZE, SIZE,
                SIZE, null);
        assertEquals(2, patch.kindCount());
        for (int tile = 0; tile < patch.tileCount(); tile++) {
            int first = patch.groupCounts()[patch.group(tile, 0)];
            int second = patch.groupCounts()[patch.group(tile, 1)];
            assertEquals(first + second, patch.tileClumps(tile));
            assertEquals(0.5F, first / (float) (first + second), 0.1F, "tile " + tile);
        }
    }

    @Test
    public void testClusteringKeepsTheKindsWeights() {
        int[][] kinds = new int[8][];
        float[][] weights = new float[8][];
        kinds[GRASS] = new int[] {0, 1};
        weights[GRASS] = new float[] {0.75F, 1F};
        float[] clustering = new float[8];
        for (float amount : new float[] {0F, 0.5F}) {
            clustering[GRASS] = amount;
            GrassPalette palette = new GrassPalette(DENSITIES, kinds, weights, clustering, 2);
            GrassPatchData patch = GrassScatter.scatter(mesh(FLAT, GRASS, OPEN_SKY), palette, 0, 0, 0, 1F, SIZE,
                    SIZE, SIZE, null);
            int first = 0, total = 0;
            for (int tile = 0; tile < patch.tileCount(); tile++) {
                first += patch.groupCounts()[patch.group(tile, 0)];
                total += patch.tileClumps(tile);
            }
            assertEquals(0.75F, first / (float) total, 0.1F, "clustering " + amount);
        }
    }

    @Test
    public void testPatchRollsGatherNeighboursAndSpreadEvenly() {
        // How often points a cell apart roll the same side of 0.75: independent rolls agree
        // 0.75^2 + 0.25^2 = 62.5% of the time, points mostly in one patch far more.
        int same = 0, pairs = 0, below = 0;
        for (float x = 0.5F; x < 200F; x += 1F) {
            for (float z = 0.5F; z < 200F; z += 1F) {
                float roll = GrassScatter.patchRoll(x, z);
                assertTrue(roll >= 0F && roll < 1F);
                boolean a = roll < 0.75F, b = GrassScatter.patchRoll(x + 1F, z) < 0.75F;
                same += a == b ? 1 : 0;
                below += a ? 1 : 0;
                pairs++;
            }
        }
        assertTrue(same / (float) pairs > 0.8F, "neighbours share a patch: " + same / (float) pairs);
        assertEquals(0.75F, below / (float) pairs, 0.03F, "rolls are uniform over the patches");
    }

    @Test
    public void testTilesAreSortedByRankAndThinEvenly() {
        GrassPatchData patch = scatter(mesh(FLAT, GRASS, OPEN_SKY));
        int tiles = SIZE / GrassSettings.TILE_CELLS;
        assertEquals(tiles, patch.tilesX());
        assertEquals(tiles, patch.tilesZ());
        int total = 0;
        ByteBuffer instances = patch.instances().order(ByteOrder.nativeOrder());
        for (int tile = 0; tile < patch.tileCount(); tile++) {
            int group = patch.group(tile, 0);
            int first = patch.groupOffsets()[group];
            int count = patch.groupCounts()[group];
            assertEquals(total, first, "groups are contiguous");
            total += count;
            float tileSize = patch.tileSize();
            int tileX = tile / patch.tilesZ(), tileZ = tile % patch.tilesZ();
            for (int clump = first; clump < first + count; clump++) {
                if (clump > first) {
                    assertTrue(patch.ranks()[clump] >= patch.ranks()[clump - 1], "sorted by rank");
                }
                float x = position(patch, clump, 0), z = position(patch, clump, 2);
                assertTrue(x >= tileX * tileSize - 1e-3F && x <= (tileX + 1) * tileSize + 1e-3F, "x in its tile");
                assertTrue(z >= tileZ * tileSize - 1e-3F && z <= (tileZ + 1) * tileSize + 1e-3F, "z in its tile");
                // The stored rank is the one the CPU counts with.
                int rank = instances.getShort(clump * GrassScatter.STRIDE + 6) & 0xFFFF;
                assertEquals(patch.ranks()[clump], rank / 65535F, 1e-6F);
            }
            // Half the density draws about half the clumps.
            assertEquals(count * 0.5F, patch.countBelow(group, 0.5F), count * 0.15F + 2F);
            assertEquals(count, patch.countBelow(group, 1.01F));
            assertEquals(0, patch.countBelow(group, 0F));
        }
        assertEquals(patch.clumpCount(), total);
    }

    @Test
    public void testLevelsOfDetailFallOffWithDistance() {
        assertEquals(1F, GrassSettings.densityAt(0F), 0F);
        assertEquals(1F, GrassSettings.densityAt(GrassSettings.DENSITY_FULL_DISTANCE), 0F);
        assertEquals(GrassSettings.MIN_DENSITY, GrassSettings.densityAt(GrassSettings.DENSITY_MIN_DISTANCE), 1e-6F);
        assertEquals(0F, GrassSettings.densityAt(GrassSettings.FADE_END_DISTANCE), 0F);
        float last = 1F;
        float lastBlades = 7F;
        for (float distance = 0F; distance < GrassSettings.FADE_END_DISTANCE + 5F; distance += 0.5F) {
            float density = GrassSettings.densityAt(distance);
            assertTrue(density <= last + 1e-6F, "never rises with distance");
            last = density;
            float blades = GrassSettings.bladesAt(distance, 7);
            assertTrue(blades <= lastBlades + 1e-6F && blades >= 1F);
            lastBlades = blades;
            // Enough blades are drawn for the shader to fade the last one.
            assertTrue(GrassSettings.drawnBlades(distance, 7) >= blades - 1e-4F);
        }
        assertEquals(7, GrassSettings.drawnBlades(0F, 7));
        assertEquals(1, GrassSettings.drawnBlades(GrassSettings.CLUMP_SINGLE_DISTANCE, 7));
        assertEquals(0, GrassSettings.lodAt(0F));
        assertEquals(GrassSettings.LOD_SEGMENTS.length - 1, GrassSettings.lodAt(GrassSettings.FADE_END_DISTANCE));
    }
}
