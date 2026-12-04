package com.branwilliams.bundi.voxel.world.lighting;

import com.branwilliams.bundi.engine.util.Grid3i;
import com.branwilliams.bundi.voxel.VoxelConstants;
import com.branwilliams.bundi.voxel.util.LightUtils;
import com.branwilliams.bundi.voxel.voxels.Voxel;
import com.branwilliams.bundi.voxel.voxels.VoxelRegistry;
import com.branwilliams.bundi.voxel.world.VoxelWorld;
import com.branwilliams.bundi.voxel.world.chunk.IntGrid;
import com.branwilliams.bundi.voxel.world.chunk.VoxelChunk;
import org.joml.Vector3i;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedList;
import java.util.Queue;

import static com.branwilliams.bundi.voxel.VoxelConstants.ZERO_LIGHT;
import static com.branwilliams.bundi.voxel.util.LightUtils.packSun;
import static com.branwilliams.bundi.voxel.util.LightUtils.unpackSun;

public class SunLightUpdater {

    private static final int MAX_SUN_LIGHT = 15;

    private static final int MAX_ITERATIONS = 1_000_000;

    private final Logger log = LoggerFactory.getLogger(getClass());

    private Queue<SunLightAddition> sunLightAdditionQueue;

    private Queue<SunLightRemoval> sunLightRemovalQueue;

    private int iterations;

    public SunLightUpdater() {
        this.sunLightAdditionQueue = new LinkedList<>();
        this.sunLightRemovalQueue = new LinkedList<>();
    }

    public void updateSunlight(VoxelRegistry voxelRegistry, VoxelWorld voxelWorld, VoxelChunk voxelChunk) {
        IntGrid voxels = voxelChunk.getKernel();

        for (int x = 0; x < VoxelConstants.CHUNK_X_SIZE; x++) {
            for (int z = 0; z < VoxelConstants.CHUNK_Z_SIZE; z++) {
                int y = VoxelConstants.CHUNK_Y_SIZE - 1;
                while (y > 0) {
                    Voxel voxel = voxelRegistry.getVoxel(voxels.getValue(x, y, z));
                    if (voxel.isAir() || !voxel.isOpaque()) {
                        int light = voxelChunk.getLight(x, y, z);
                        voxelChunk.setLight(packSun(MAX_SUN_LIGHT, light), x, y, z);
                        addSunLightAdditionUpdate(voxelChunk.chunkPos.getWorldX() + x, y, voxelChunk.chunkPos.getWorldZ() + z);
                    } else {
                        break;
                    }
                    y--;
                }
            }
        }
    }

    private boolean isAdjacentToOpaqueVoxel(VoxelRegistry voxelRegistry, VoxelWorld voxelWorld, VoxelChunk voxelChunk,
                                            int x, int y, int z) {
        float realX = voxelChunk.chunkPos.getWorldX() + x;
        float realZ = voxelChunk.chunkPos.getWorldZ() + z;
        Voxel lower = voxelWorld.getChunks().getVoxelAtPosition(realX, y - 1, realZ);
        Voxel left = voxelWorld.getChunks().getVoxelAtPosition(realX - 1, y, realZ);
        Voxel right = voxelWorld.getChunks().getVoxelAtPosition(realX + 1, y, realZ);
        Voxel front = voxelWorld.getChunks().getVoxelAtPosition(realX, y, realZ + 1);
        Voxel back = voxelWorld.getChunks().getVoxelAtPosition(realX, y, realZ - 1);
        return lower.isOpaque() || left.isOpaque() || right.isOpaque() | front.isOpaque() || back.isOpaque();
    }

    public void propagateSunLightAdditions(VoxelWorld world) {
        this.iterations = 0;
        if (!sunLightAdditionQueue.isEmpty()) {
            log.info("SunLight update has {} additions to compute!", sunLightAdditionQueue.size());
        }
        while (!sunLightAdditionQueue.isEmpty()) {
            SunLightAddition lightAddition = sunLightAdditionQueue.poll();
            Vector3i pos = lightAddition.getPos();
            int light = world.getChunks().getLightAtPosition(pos.x, pos.y, pos.z);
            propagateLightForSun(this::propagateLightAdditionForSun, this::propagateLightAdditionForSunDownward,
                    world, pos.x, pos.y, pos.z, light);
            this.iterations++;
            if (iterations > MAX_ITERATIONS) {
                log.info("SunLight addition update had over {} iterations. Too many updates! Pausing for now...",
                        MAX_ITERATIONS);
                break;
            }
        }
        if (iterations > 1) {
            log.info("SunLight addition update ended with {} iterations.", iterations);
        }
    }

    protected void propagateLightAdditionForSun(VoxelWorld world, float x, float y, float z, int light) {
        propagateLightAdditionForSunInternal(world, x, y, z, light, false);
    }

    protected void propagateLightAdditionForSunDownward(VoxelWorld world, float x, float y, float z, int light) {
        propagateLightAdditionForSunInternal(world, x, y, z, light, true);
    }

    protected void propagateLightAdditionForSunInternal(VoxelWorld world, float x, float y, float z, int light,
                                                boolean downward) {
        Voxel voxel = world.getChunks().getVoxelAtPosition(x, y, z);
        int sun = unpackSun(light);
        int neighborLight = world.getChunks().getLightAtPosition(x, y, z);
        int neighborSun = unpackSun(neighborLight);

        if (!voxel.isOpaque() && sun > neighborSun + 2) {
            int newLight;

            if (downward) {
                newLight = packSun(sun, neighborLight);
            } else {
                newLight = packSun(sun - 1, neighborLight);
            }

            world.getChunks().setLightAtPosition(newLight, x, y, z);
            addSunLightAdditionUpdate(x, y, z);
        }

//        checkIterations();
    }

    public void propagateSunLightRemovals(VoxelWorld world) {
        this.iterations = 0;
        if (!sunLightRemovalQueue.isEmpty()) {
            log.info("SunLight update has {} removals to compute!", sunLightRemovalQueue.size());
        }
        while (!sunLightRemovalQueue.isEmpty()) {
            SunLightRemoval lightRemoval = sunLightRemovalQueue.poll();
            Vector3i pos = lightRemoval.getPos();
            propagateLightForSun(this::propagateLightRemovalForSun, this::propagateLightRemovalForSunDownward,
                    world, pos.x, pos.y, pos.z, lightRemoval.getValue());
            this.iterations++;
            if (iterations > MAX_ITERATIONS) {
                log.info("SunLight removal update had over {} iterations. Too many updates! Pausing for now...",
                        MAX_ITERATIONS);
                break;
            }
        }

        if (iterations > 1) {
            log.info("SunLight removal update ended with {} iterations.", iterations);
        }
    }

    protected void propagateLightRemovalForSun(VoxelWorld world, float x, float y, float z, int light) {
        propagateLightRemovalForSunInternal(world, x, y, z, light, false);
    }

    protected void propagateLightRemovalForSunDownward(VoxelWorld world, float x, float y, float z, int light) {
        propagateLightRemovalForSunInternal(world, x, y, z, light, true);
    }

    protected void propagateLightRemovalForSunInternal(VoxelWorld world, float x, float y, float z, int sunToRemove,
                                                        boolean downward) {
        int neighborLight = world.getChunks().getLightAtPosition(x, y, z);
        int neighborSun = unpackSun(neighborLight);

        if (neighborSun > ZERO_LIGHT) {
            if (sunToRemove > neighborSun || (sunToRemove >= MAX_SUN_LIGHT && downward)) {
                int lightAfterRemoval = LightUtils.packSun(ZERO_LIGHT, neighborLight);
                world.getChunks().setLightAtPosition(lightAfterRemoval, x, y, z);
                addSunLightRemovalUpdate(x, y, z, neighborSun);
                neighborSun = ZERO_LIGHT;
            }

            if (neighborSun > ZERO_LIGHT && neighborSun > sunToRemove) {
                addSunLightAdditionUpdate(x, y, z);
            }
        }

//        checkIterations();
    }


    /**
     * A lil thang to prevent us from crashing! BFS can blow up sometimes.
     * */
    private void checkIterations() {
        iterations++;
        if (iterations > MAX_ITERATIONS) {
            log.info("SunLight update had over {} iterations. Too many updates!", MAX_ITERATIONS);
            sunLightAdditionQueue.clear();
        }
    }

    protected void propagateLightForSun(LightFastFloodFillConsumer consumer,
                                        LightFastFloodFillConsumer downwardConsumer,
                                        VoxelWorld world, float x, float y, float z, int light) {
        consumer.consume(world, x - 1, y, z, light);
        consumer.consume(world, x + 1, y, z, light);
        downwardConsumer.consume(world, x, y - 1, z, light);
        consumer.consume(world, x, y + 1, z, light);
        consumer.consume(world, x, y, z - 1, light);
        consumer.consume(world, x, y, z + 1, light);
    }

    public void addSunLightAdditionUpdate(float x, float y, float z) {
        addSunLightAdditionUpdate(new SunLightAddition(new Vector3i((int) x, (int) y, (int) z)));
    }

    public void addSunLightAdditionUpdate(SunLightAddition lightAddition) {
        sunLightAdditionQueue.add(lightAddition);
    }

    public void addSunLightRemovalUpdate(float x, float y, float z, int value) {
        addSunLightRemovalUpdate(new SunLightRemoval(new Vector3i((int) x, (int) y, (int) z), value));
    }

    public void addSunLightRemovalUpdate(SunLightRemoval lightRemoval) {
        sunLightRemovalQueue.add(lightRemoval);
    }
}
