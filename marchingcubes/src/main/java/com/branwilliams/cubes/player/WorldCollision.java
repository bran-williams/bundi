package com.branwilliams.cubes.player;

import com.branwilliams.cubes.math.RaycastResult;
import com.branwilliams.cubes.world.ChunkColumn;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import org.joml.Vector3f;

/**
 * The live world as a {@link CollisionWorld}.
 */
public class WorldCollision implements CollisionWorld {

    private final MarchingCubeWorld world;

    public WorldCollision(MarchingCubeWorld world) {
        this.world = world;
    }

    @Override
    public float getCubeSize() {
        return world.getCubeSize();
    }

    @Override
    public float getIsoLevel() {
        return world.getIsoLevel();
    }

    @Override
    public float getDensity(int gridX, int gridY, int gridZ) {
        return world.getDensity(gridX, gridY, gridZ);
    }

    @Override
    public RaycastResult raycast(Vector3f origin, Vector3f direction, float distance) {
        return world.raycast(origin, direction, distance);
    }

    @Override
    public float getWaterFraction(int gridX, int gridY, int gridZ) {
        return world.getWaterFraction(gridX, gridY, gridZ);
    }

    @Override
    public boolean hasTerrain(float worldX, float worldZ) {
        ChunkColumn column = world.getColumnAtGrid(world.toGrid(worldX), world.toGrid(worldZ));
        return column != null && column.hasData();
    }

    @Override
    public float getTopY() {
        return world.getWorldProperties().getWorldHeight() * world.getCubeSize();
    }
}
