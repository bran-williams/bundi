package com.branwilliams.bundi.voxel.world.generator;

import com.branwilliams.bundi.engine.util.Grid3i;
import com.branwilliams.bundi.voxel.VoxelConstants;
import com.branwilliams.bundi.voxel.util.GenerationUtils;
import com.branwilliams.bundi.voxel.voxels.VoxelRegistry;
import com.branwilliams.bundi.voxel.world.chunk.IntGrid;

public abstract class VoxelChunkGenerationLayer {

    public void generate(int chunkX, int chunkZ, VoxelRegistry voxelRegistry, IntGrid kernel) {
        float noiseX = chunkX;
        float noiseY = 0;
        float noiseZ = chunkZ;

        // Ensure the edges of each tile matches.
        noiseX = noiseX - noiseX * (1F / VoxelConstants.CHUNK_X_SIZE);
        noiseY = noiseY - noiseY * (1F / VoxelConstants.CHUNK_Y_SIZE);
        noiseZ = noiseZ - noiseZ * (1F / VoxelConstants.CHUNK_Z_SIZE);

        float noiseScale = GenerationUtils.defaultNoiseScale();

        generate(noiseScale, noiseX, noiseY, noiseZ, chunkX, chunkZ, voxelRegistry, kernel);
    }

    public abstract void generate(float noiseScale, float noiseX, float noiseY, float noiseZ,
                                  int chunkX, int chunkZ, VoxelRegistry voxelRegistry, IntGrid kernel);
}
