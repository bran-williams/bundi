package com.branwilliams.bundi.voxel.task;


import com.branwilliams.bundi.voxel.voxels.VoxelRegistry;
import com.branwilliams.bundi.voxel.world.VoxelWorld;
import com.branwilliams.bundi.voxel.world.chunk.ChunkLoader;
import com.branwilliams.bundi.voxel.world.chunk.ChunkPos;
import com.branwilliams.bundi.voxel.world.chunk.VoxelChunk;
import com.branwilliams.bundi.voxel.world.generator.VoxelChunkGenerator;
import com.branwilliams.bundi.voxel.world.lighting.SunLightUpdater;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

public class VoxelChunkLoadTask implements Runnable {

    private final Logger log = LoggerFactory.getLogger(getClass());

    private final VoxelChunkGenerator voxelChunkGenerator;

    private final VoxelRegistry voxelRegistry;

    private final ChunkLoader chunkLoader;

    private final List<ChunkPos> chunksToLoad;

    public VoxelChunkLoadTask(VoxelChunkGenerator voxelChunkGenerator, VoxelRegistry voxelRegistry,
                              ChunkLoader chunkLoader, List<ChunkPos> chunksToLoad) {
        this.voxelChunkGenerator = voxelChunkGenerator;
        this.voxelRegistry = voxelRegistry;
        this.chunkLoader = chunkLoader;
        this.chunksToLoad = chunksToLoad;
    }

    @Override
    public void run() {
        log.info("Generating {} chunks!", chunksToLoad.size());
        chunkLoader.getLoadedChunkQueueLock().lock();

        List<VoxelChunk> voxelChunks = new ArrayList<>();
        for (ChunkPos chunkPos : chunksToLoad) {
            VoxelChunk voxelChunk = voxelChunkGenerator.generateChunk(voxelRegistry, chunkPos.getX(), chunkPos.getZ());
            voxelChunks.add(voxelChunk);
        }

        chunkLoader.enqueueChunks(voxelChunks);
        chunkLoader.getLoading().set(false);

        log.info("Done generating {} chunks!", chunksToLoad.size());
        chunkLoader.getLoadedChunkQueueLock().unlock();
    }

}
