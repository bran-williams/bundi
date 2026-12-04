package com.branwilliams.bundi.voxel.world.chunk;

import com.branwilliams.bundi.voxel.task.VoxelChunkLoadTask;
import com.branwilliams.bundi.voxel.voxels.VoxelRegistry;
import com.branwilliams.bundi.voxel.world.VoxelWorld;
import com.branwilliams.bundi.voxel.world.generator.VoxelChunkGenerator;
import com.branwilliams.bundi.voxel.world.lighting.SunLightUpdater;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class ChunkLoader {

    private final Logger log = LoggerFactory.getLogger(getClass());

    private Queue<VoxelChunk> loadedChunkQueue;

    private ReentrantLock loadedChunkQueueLock;

    private Set<ChunkPos> chunksQueued;

    private AtomicBoolean loading;
    public ChunkLoader() {
        this.loadedChunkQueue = new LinkedList<>();
        this.loadedChunkQueueLock = new ReentrantLock();
        this.chunksQueued = new HashSet<>();
        this.loading = new AtomicBoolean();
    }

    public Thread startChunkLoadTask(VoxelChunkGenerator voxelChunkGenerator, VoxelRegistry voxelRegistry,
                                     List<ChunkPos> chunksToLoad) {
        if (loading.get()) {
            return null;
        }

        chunksToLoad = chunksToLoad.stream()
                .filter(chunkPos -> !chunksQueued.contains(chunkPos))
                .collect(Collectors.toList());
        chunksToLoad.forEach(chunkPos -> chunksQueued.add(chunkPos));

        if (chunksToLoad.size() > 0) {
            log.info("Starting thread to load {} chunks!", chunksToLoad.size());

            VoxelChunkLoadTask voxelChunkLoadTask = new VoxelChunkLoadTask(voxelChunkGenerator,
                    voxelRegistry, this, chunksToLoad);
            Thread thread = new Thread(voxelChunkLoadTask);
            thread.start();
            this.loading.set(true);
            return thread;
        }

        return null;
    }

    public void enqueueChunks(List<VoxelChunk> voxelChunks) {
        loadedChunkQueue.addAll(voxelChunks);
    }

    public void forEachChunk(Consumer<VoxelChunk> consumer) {
        if (loadedChunkQueueLock.tryLock()) {
            loadedChunkQueue.forEach(consumer);
            loadedChunkQueue.clear();
            loadedChunkQueueLock.unlock();
        }
    }

    public ReentrantLock getLoadedChunkQueueLock() {
        return loadedChunkQueueLock;
    }

    public AtomicBoolean getLoading() {
        return loading;
    }
}
