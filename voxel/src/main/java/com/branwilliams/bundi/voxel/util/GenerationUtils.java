package com.branwilliams.bundi.voxel.util;

import com.branwilliams.bundi.engine.util.Mathf;
import com.branwilliams.bundi.voxel.VoxelConstants;

public final class GenerationUtils {

    private GenerationUtils() {}

    public static float defaultNoiseScale() {
        float noiseScale = 1F / (Mathf.average(VoxelConstants.CHUNK_X_SIZE, VoxelConstants.CHUNK_Z_SIZE));
        return noiseScale;
    }

    public static float toNoiseX(float noiseScale, float noiseX, int kernelX) {
        return (noiseX * VoxelConstants.CHUNK_X_SIZE + kernelX + 1) * noiseScale;
    }

    public static float toNoiseY(float noiseScale, float noiseY, int kernelY) {
        return (noiseY * VoxelConstants.CHUNK_Y_SIZE + kernelY + 1) * noiseScale;
    }

    public static float toNoiseZ(float noiseScale, float noiseZ, int kernelZ) {
        return (noiseZ * VoxelConstants.CHUNK_Z_SIZE + kernelZ + 1) * noiseScale;
    }
}
