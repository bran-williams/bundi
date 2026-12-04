package com.branwilliams.cubes.terrain;

/**
 * Chooses the material of a generated grid point.
 */
@FunctionalInterface
public interface MaterialRule {

    /**
     * @param x The point's world position. Likewise for y and z.
     * @param density The point's density.
     * @param depth How many solid points there are from this point up to the first empty point above it, counting
     *              this one: 1 for a point at the surface, 0 for an empty point. Counting stops at
     *              {@link #maxDepth()} + 1.
     * @param upness How much the nearby surface faces up: the up component of its unit normal, from 1 (flat ground)
     *               through 0 (a vertical cliff) to -1 (a ceiling). Computed only for solid points within
     *               {@link #maxDepth()} of the surface; 1 elsewhere.
     * @return The material id for the point. Empty points may return any id; it shows if they are filled later.
     * */
    int material(float x, float y, float z, float density, int depth, float upness);

    /**
     * @return The deepest depth this rule distinguishes; the generator only looks this far above each point.
     * */
    default int maxDepth() {
        return 0;
    }
}
