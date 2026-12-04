package com.branwilliams.cubes.terrain;

/**
 * Fills a new chunk's densities and materials.
 */
public interface TerrainGenerator {

    /**
     * @param data The chunk to fill.
     * @param originX The world grid coordinate of the chunk's first point. Likewise for Y and Z.
     * @param cubeSize The size of a grid cell in world units.
     * */
    void generate(TerrainChunkData data, int originX, int originY, int originZ, float cubeSize);

    /**
     * @return The density at a world position, without generating anything, or NaN if this generator can't tell.
     * Used for a cheap look at terrain that isn't loaded (e.g. whether the far sea covers it).
     * */
    default float densityAt(float x, float y, float z) {
        return Float.NaN;
    }
}
