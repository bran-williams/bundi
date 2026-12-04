package com.branwilliams.cubes.grass;

import java.nio.ByteBuffer;

/**
 * The grass clumps of one section, ready to upload: built on a worker by {@link GrassScatter}, uploaded on the main
 * thread by {@link GrassPatch}.
 * <br/><br/>
 * Clumps are grouped by tile (x-major over {@code tilesX} x {@code tilesZ} tiles) and, within a tile, by kind (group
 * {@code tile * kindCount + kind}); within a group they are sorted by rank, so the first n of a group are an even
 * thinning of it (see {@link GrassSettings}).
 *
 * @param instances {@link GrassScatter#STRIDE} bytes per clump, in group and rank order; null when there are none.
 * @param positionMin The section-local position that stored coordinates of 0 stand for; {@code positionExtent} is
 *                    the span stored coordinates of 1 reach. x, y, z each.
 * @param groupOffsets The index of each group's first clump.
 * @param groupCounts The number of clumps in each group.
 * @param tileMinY The lowest clump root in each tile, section-local; undefined for empty tiles.
 * @param tileMaxY The highest clump root in each tile, section-local; undefined for empty tiles.
 * @param ranks Each clump's rank (as stored, so it matches what the shader sees), in instance order.
 */
public record GrassPatchData(ByteBuffer instances, int clumpCount, int tilesX, int tilesZ, float tileSize,
                             int kindCount, float[] positionMin, float[] positionExtent, int[] groupOffsets,
                             int[] groupCounts, float[] tileMinY, float[] tileMaxY, float[] ranks) {

    /**
     * @return Patch data with no grass.
     * */
    public static GrassPatchData empty() {
        return new GrassPatchData(null, 0, 1, 1, 1F, 1, new float[3], new float[] {1F, 1F, 1F}, new int[1],
                new int[1], new float[1], new float[1], new float[0]);
    }

    /**
     * @return True if no grass grows in the section.
     * */
    public boolean isEmpty() {
        return clumpCount == 0;
    }

    public int tileCount() {
        return tilesX * tilesZ;
    }

    public int group(int tile, int kind) {
        return tile * kindCount + kind;
    }

    /**
     * @return The number of clumps in the tile, of every kind.
     * */
    public int tileClumps(int tile) {
        int count = 0;
        for (int kind = 0; kind < kindCount; kind++) {
            count += groupCounts[group(tile, kind)];
        }
        return count;
    }

    /**
     * @return How many of the group's clumps have a rank below the density: the clumps to draw at that density.
     * */
    public int countBelow(int group, float density) {
        int low = groupOffsets[group];
        int high = low + groupCounts[group];
        int start = low;
        // Upper bound: the first clump whose rank is not below the density.
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (ranks[mid] < density) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low - start;
    }

    /**
     * @return The same layout and ranks without the instance bytes, once they are on the GPU.
     * */
    public GrassPatchData withoutInstances() {
        return new GrassPatchData(null, clumpCount, tilesX, tilesZ, tileSize, kindCount, positionMin,
                positionExtent, groupOffsets, groupCounts, tileMinY, tileMaxY, ranks);
    }

    /**
     * @return The bytes the upload sends to the GPU.
     * */
    public long byteSize() {
        return (long) clumpCount * GrassScatter.STRIDE;
    }
}
