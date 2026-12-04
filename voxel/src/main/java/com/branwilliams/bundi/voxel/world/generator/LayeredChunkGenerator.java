package com.branwilliams.bundi.voxel.world.generator;

import com.branwilliams.bundi.engine.util.Grid3i;
import com.branwilliams.bundi.engine.util.Mathf;
import com.branwilliams.bundi.engine.util.noise.Noise;
import com.branwilliams.bundi.voxel.VoxelConstants;
import com.branwilliams.bundi.voxel.voxels.Voxel;
import com.branwilliams.bundi.voxel.voxels.VoxelRegistry;
import com.branwilliams.bundi.voxel.voxels.Voxels;
import com.branwilliams.bundi.voxel.world.chunk.ChunkPos;
import com.branwilliams.bundi.voxel.world.chunk.IntGrid;
import com.branwilliams.bundi.voxel.world.chunk.VoxelChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Created by Brandon Williams on 11/15/2018.
 */
public class LayeredChunkGenerator implements VoxelChunkGenerator {

    private List<VoxelChunkGenerationLayer> voxelChunkGenerationLayers;

    public LayeredChunkGenerator() {
        this.voxelChunkGenerationLayers = new ArrayList<>();
    }

    /**
     * Generates a kernel for a single chunk.
     * */
    @Override
    public VoxelChunk generateChunk(VoxelRegistry voxelRegistry, int chunkX, int chunkZ) {
        IntGrid kernel = new IntGrid(VoxelConstants.CHUNK_X_SIZE, VoxelConstants.CHUNK_Y_SIZE,
                VoxelConstants.CHUNK_Z_SIZE);

        for (VoxelChunkGenerationLayer voxelChunkGenerationLayer : voxelChunkGenerationLayers) {
            voxelChunkGenerationLayer.generate(chunkX, chunkZ, voxelRegistry, kernel);
        }

        return new VoxelChunk(new ChunkPos(chunkX, chunkZ), kernel);
    }

    public boolean add(VoxelChunkGenerationLayer voxelChunkGenerationLayer) {
        return voxelChunkGenerationLayers.add(voxelChunkGenerationLayer);
    }
}
