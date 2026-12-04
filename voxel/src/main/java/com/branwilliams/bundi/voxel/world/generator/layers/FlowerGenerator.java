package com.branwilliams.bundi.voxel.world.generator.layers;

import com.branwilliams.bundi.engine.util.Grid3i;
import com.branwilliams.bundi.engine.util.Mathf;
import com.branwilliams.bundi.engine.util.noise.LayeredNoise;
import com.branwilliams.bundi.engine.util.noise.Noise;
import com.branwilliams.bundi.engine.util.noise.OpenSimplexNoise;
import com.branwilliams.bundi.voxel.VoxelConstants;
import com.branwilliams.bundi.voxel.util.GenerationUtils;
import com.branwilliams.bundi.voxel.voxels.Voxel;
import com.branwilliams.bundi.voxel.voxels.VoxelRegistry;
import com.branwilliams.bundi.voxel.voxels.Voxels;
import com.branwilliams.bundi.voxel.world.chunk.IntGrid;
import com.branwilliams.bundi.voxel.world.generator.VoxelChunkGenerationLayer;

public class FlowerGenerator extends VoxelChunkGenerationLayer {

    private static final double SOME_THRESHOLD = 0.05D;

    private final Noise noise;

    public FlowerGenerator() {
        this.noise = new LayeredNoise(new OpenSimplexNoise(), 2);
    }

    @Override
    public void generate(float noiseScale, float noiseX, float noiseY, float noiseZ, int chunkX, int chunkZ,
                         VoxelRegistry voxelRegistry, IntGrid kernel) {

        for (int x = 0; x < VoxelConstants.CHUNK_X_SIZE; x++) {
            float nx = GenerationUtils.toNoiseX(noiseScale, noiseX, x);

            for (int z = 0; z < VoxelConstants.CHUNK_Z_SIZE; z++) {
                float nz = GenerationUtils.toNoiseZ(noiseScale, noiseZ, z);

                int y = VoxelConstants.CHUNK_Y_SIZE - 1;
                float ny = GenerationUtils.toNoiseY(noiseScale, noiseY, y);

                // find topmost opaque block
                while (y >= 0) {
                    Voxel voxel = voxelRegistry.getVoxel(kernel.getValue(x, y, z));

                    if (!voxel.isAir() && voxel.isOpaque()) {
                        break;
                    }

                    y--;
                }

                Voxel topVoxel = voxelRegistry.getVoxel(kernel.getValue(x, y, z));
                if (Voxels.grass.equals(topVoxel) && noise.noise(nx, ny, nz) <= SOME_THRESHOLD) {
                    kernel.setValue(voxelRegistry.getUniqueId(Voxels.flower), x, y + 1, z);
                }

            }
        }
    }

}
