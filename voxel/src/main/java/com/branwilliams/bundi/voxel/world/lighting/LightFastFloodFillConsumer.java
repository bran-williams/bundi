package com.branwilliams.bundi.voxel.world.lighting;

import com.branwilliams.bundi.voxel.world.VoxelWorld;

@FunctionalInterface
public interface LightFastFloodFillConsumer {
    void consume(VoxelWorld world, float x, float y, float z, int light);
}
