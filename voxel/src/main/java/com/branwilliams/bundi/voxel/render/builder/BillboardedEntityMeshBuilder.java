package com.branwilliams.bundi.voxel.render.builder;

import com.branwilliams.bundi.voxel.render.mesh.BillboardedEntityMesh;
import com.branwilliams.bundi.voxel.render.mesh.ChunkMesh;
import com.branwilliams.bundi.voxel.world.VoxelWorld;
import com.branwilliams.bundi.voxel.world.chunk.VoxelChunk;

public interface BillboardedEntityMeshBuilder {

    void init();

    boolean rebuildBillboardedEntityMesh(BillboardedEntityMesh billboardedEntityMesh);

}
