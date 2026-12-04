package com.branwilliams.bundi.voxel.world.generator.layers;

import com.branwilliams.bundi.engine.util.Grid3i;
import com.branwilliams.bundi.engine.util.Mathf;
import com.branwilliams.bundi.engine.util.noise.Noise;
import com.branwilliams.bundi.engine.util.noise.OpenSimplexNoise;
import com.branwilliams.bundi.voxel.VoxelConstants;
import com.branwilliams.bundi.voxel.util.GenerationUtils;
import com.branwilliams.bundi.voxel.voxels.Voxel;
import com.branwilliams.bundi.voxel.voxels.VoxelRegistry;
import com.branwilliams.bundi.voxel.voxels.Voxels;
import com.branwilliams.bundi.voxel.world.chunk.IntGrid;
import com.branwilliams.bundi.voxel.world.generator.VoxelChunkGenerationLayer;

import java.util.Random;

public class GrassAndCavesGenerator extends VoxelChunkGenerationLayer {


    /** This is the threshold for a noise value to become a voxel. */
    private static final float TOPSOIL_GENERATION_THRESHOLD = 0.135F;

    private static final float CAVE_GENERATION_THRESHOLD = 0.7F;

    private final Noise caveNoise;

    private final Noise topsoilNoise;

    private final Random random;

    public GrassAndCavesGenerator(Noise caveNoise, Noise topsoilNoise) {
        this.caveNoise = caveNoise;
        this.topsoilNoise = topsoilNoise;
        this.random = new Random(caveNoise.hashCode());
    }

    @Override
    public void generate(float noiseScale, float noiseX, float noiseY, float noiseZ, int chunkX, int chunkZ,
                         VoxelRegistry voxelRegistry, IntGrid kernel) {
        for (int i = 0; i < VoxelConstants.CHUNK_X_SIZE; i++) {
            float nx = GenerationUtils.toNoiseX(noiseScale, noiseX, i);

            for (int j = VoxelConstants.CHUNK_Y_SIZE - 1; j >= 0; j--) {
                float ny = GenerationUtils.toNoiseY(noiseScale, noiseY, j);

                for (int k = 0; k < VoxelConstants.CHUNK_Z_SIZE; k++) {
                    float nz = GenerationUtils.toNoiseZ(noiseScale, noiseZ, k);

                    Voxel voxel = determineVoxel(voxelRegistry, kernel, nx, ny, nz, i, j, k);

                    kernel.setValue(voxelRegistry.getUniqueId(voxel), i, j, k);
                }
            }
        }
    }

    private float clampNoise(float noise) {
        // Change the -1 ~ 1 noise value to 0 ~ 1.
        return (Mathf.clamp(noise, 1F) + 1F) * 0.5F;
    }

    private Voxel determineVoxel(VoxelRegistry voxelRegistry, IntGrid kernel, float nx, float ny, float nz,
                                 int kernelX, int kernelY, int kernelZ) {
        // Gradient in the y-axis
        float gradient = 1F - ((float) kernelY / (float) VoxelConstants.CHUNK_Y_SIZE);

        Voxel voxel = Voxels.air;
        if (kernelY <= 60) {
            voxel = generateCaves(kernel, nx, ny, nz, kernelX, kernelY, kernelZ);
        } else if (gradient * clampNoise((float) topsoilNoise.noise(nx, ny, nz)) > TOPSOIL_GENERATION_THRESHOLD) {
            voxel = generateTopsoil(voxelRegistry, kernel, nx, ny, nz, kernelX, kernelY, kernelZ);
        }

        // bottom layer becomes bedrock.
        if (kernelY == 0) {
            voxel = Voxels.bedrock;
        }

        return voxel;
    }

    private Voxel generateCaves(IntGrid kernel, float nx, float ny, float nz, int kernelX, int kernelY,
                                int kernelZ) {
        return clampNoise((float) caveNoise.noise(nx, ny, nz)) > CAVE_GENERATION_THRESHOLD ? Voxels.air : Voxels.stone;
    }

    private Voxel generateTopsoil(VoxelRegistry voxelRegistry, IntGrid kernel, float nx, float ny, float nz,
                                  int kernelX, int kernelY, int kernelZ) {
        // top block or a block with nothing above it becomes grass.
        if (kernelY >= VoxelConstants.CHUNK_Y_SIZE - 1 || Voxel.isAir(voxelRegistry.getVoxel(kernel.getValue(kernelX,
                kernelY + 1, kernelZ)))) {
            return Voxels.grass;
        } else {
            return Voxels.dirt;
        }
    }

}
