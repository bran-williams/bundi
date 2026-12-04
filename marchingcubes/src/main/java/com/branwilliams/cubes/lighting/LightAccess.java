package com.branwilliams.cubes.lighting;

/**
 * How a {@link LightEngine} reads and writes the world, in world grid coordinates.
 * <br/><br/>
 * Points above the world read as transparent with full sky light, and ignore writes, so sky light enters through
 * the top of every column. Points in columns that aren't loaded read as {@link #ABSENT}, which stops propagation.
 */
public interface LightAccess {

    /** What {@link #getLight} returns for a point that isn't loaded. */
    int ABSENT = -1;

    /**
     * @return The point's packed light, or {@link #ABSENT}.
     * */
    int getLight(int x, int y, int z);

    void setLight(int x, int y, int z, int packedLight);

    /**
     * @return True if light passes through the point (it is empty).
     * */
    boolean isTransparent(int x, int y, int z);

    /**
     * @return The block light (packed, no sky) the point emits. Only solid points emit light.
     * */
    int getEmission(int x, int y, int z);
}
