package com.branwilliams.bundi.voxel.world.chunk;

public class ChunkWriter {

    // chunk0x0: { "palette": "palette0", "data": yes }
    // palette0: { "0" : "stone" , "1" : "dirt" }
    public void writeChunk(VoxelChunk voxelChunk) {
        voxelChunk.getKernel();
    }
}
