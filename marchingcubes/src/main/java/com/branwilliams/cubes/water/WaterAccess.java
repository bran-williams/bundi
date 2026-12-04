package com.branwilliams.cubes.water;

/**
 * How a {@link WaterSimulation} reads and writes the world, in world grid coordinates.
 */
public interface WaterAccess {

    /** What {@link #getWater} returns where there is no data: such points act as walls. */
    int ABSENT = -1;

    /**
     * @return The point's water (see {@link com.branwilliams.cubes.terrain.TerrainChunkData#WATER_FULL}), or
     * {@link #ABSENT}.
     * */
    int getWater(int x, int y, int z);

    void setWater(int x, int y, int z, int amount);

    /**
     * @return True if the point can hold water: it has data and is empty (not solid).
     * */
    boolean isOpen(int x, int y, int z);

    /**
     * @return True if water can pass from a point one step over (dx, dz, one of them 0) and one down, through the
     * square face between them: the mean density of the face's four corners (the point, the point beside it, the
     * point below it and the target) is below the iso level, so the smooth terrain shows a gap there. False if any
     * corner has no data.
     * */
    boolean isFaceOpen(int x, int y, int z, int dx, int dz);

    /**
     * @return The height of the terrain's surface under an open point whose point below is ground (between the two,
     * from their densities), or NaN where it isn't known or there is no ground right below.
     * */
    default float groundHeight(int x, int y, int z) {
        return Float.NaN;
    }

    /**
     * Water at a point is moving (or was just hit by falling water): its mesh should be rebuilt often.
     * */
    default void waterMoving(int x, int y, int z) {
    }

    /**
     * Water at a point stopped moving: its mesh should be rebuilt once more, still.
     * */
    default void waterStopped(int x, int y, int z) {
    }
}
