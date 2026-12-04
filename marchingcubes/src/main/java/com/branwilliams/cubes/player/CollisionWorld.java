package com.branwilliams.cubes.player;

import com.branwilliams.cubes.math.RaycastResult;
import org.joml.Vector3f;

/**
 * What the player's physics needs from the world: the density field, rays against the rendered surface, and water.
 * The live {@link com.branwilliams.cubes.world.MarchingCubeWorld} is adapted by {@link WorldCollision}; tests use
 * analytic fields.
 */
public interface CollisionWorld {

    float getCubeSize();

    /**
     * @return Densities at or above this are solid.
     * */
    float getIsoLevel();

    /**
     * @return The density at a grid point.
     * */
    float getDensity(int gridX, int gridY, int gridZ);

    /**
     * Intersects a ray with the surface exactly as it is rendered.
     *
     * @return The nearest hit, with its normal facing the ray's origin, or null.
     * */
    RaycastResult raycast(Vector3f origin, Vector3f direction, float distance);

    /**
     * @return How full of water the grid point's cell is, 0 to 1.
     * */
    float getWaterFraction(int gridX, int gridY, int gridZ);

    /**
     * @return True if the terrain around the world position has been generated or loaded. Where it hasn't, the world
     * reads as empty, so the player must wait rather than fall through it.
     * */
    boolean hasTerrain(float worldX, float worldZ);

    /**
     * @return The world-space height of the top of the world; nothing solid is above it.
     * */
    float getTopY();
}
