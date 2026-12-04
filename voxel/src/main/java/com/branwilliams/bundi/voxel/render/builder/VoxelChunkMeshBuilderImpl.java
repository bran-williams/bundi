package com.branwilliams.bundi.voxel.render.builder;


import com.branwilliams.bundi.engine.util.Mathf;
import com.branwilliams.bundi.voxel.VoxelConstants;
import com.branwilliams.bundi.voxel.io.VoxelTexturePack;
import com.branwilliams.bundi.voxel.math.AABB;
import com.branwilliams.bundi.voxel.render.mesh.ChunkMesh;
import com.branwilliams.bundi.voxel.render.mesh.ChunkMeshVertex;
import com.branwilliams.bundi.voxel.util.LightUtils;
import com.branwilliams.bundi.voxel.voxels.Voxel;
import com.branwilliams.bundi.voxel.voxels.VoxelFace;
import com.branwilliams.bundi.voxel.voxels.VoxelRegistry;
import com.branwilliams.bundi.voxel.world.VoxelWorld;
import com.branwilliams.bundi.voxel.world.chunk.VoxelChunk;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.branwilliams.bundi.voxel.VoxelConstants.*;

/**
 * @author Brandon
 * @since July 21, 2019
 */
public class VoxelChunkMeshBuilderImpl implements VoxelChunkMeshBuilder {

    public interface VoxelFaceBuilder {
        void createFaces(List<ChunkMeshVertex> vertices, List<Integer> indices,
                         VoxelWorld voxelWorld, VoxelChunk voxelChunk, Voxel voxel,
                         int x, int y, int z,
                         float minX, float minY, float minZ,
                         float maxX, float maxY, float maxZ);
    }

    private VoxelRegistry voxelRegistry;

    private VoxelTexturePack voxelTexturePack;

    private Map<Integer, VoxelFaceBuilder> faceBuilders;

    public VoxelChunkMeshBuilderImpl(VoxelRegistry voxelRegistry, VoxelTexturePack voxelTexturePack) {
        this.voxelRegistry = voxelRegistry;
        this.voxelTexturePack = voxelTexturePack;
        this.faceBuilders = new HashMap<>();
    }

    @Override
    public void init() {
        this.faceBuilders.clear();
        this.faceBuilders.put(RENDER_MODE_CUBE, this::createVoxelFaces);
        this.faceBuilders.put(RENDER_MODE_FLOWER, this::createFlowerFaces);
    }

    /**
     *
     * */
    @Override
    public boolean rebuildChunkMesh(VoxelWorld voxelWorld, VoxelChunk voxelChunk, ChunkMesh mesh) {
        List<ChunkMeshVertex> vertices = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();

        for (int x = 0; x < VoxelConstants.CHUNK_X_SIZE; x++) {
            for (int y = 0; y < VoxelConstants.CHUNK_Y_SIZE; y++) {
                for (int z = 0; z < VoxelConstants.CHUNK_Z_SIZE; z++) {
                    Voxel voxel = voxelRegistry.getVoxel(voxelChunk.getVoxel(x, y, z));

                    if (!Voxel.isAir(voxel)) {
                        AABB voxelAABB = voxel.getBoundingBox(Mathf.floor(x * CUBE_SIZE),
                                Mathf.floor(y * CUBE_SIZE),
                                Mathf.floor(z * CUBE_SIZE));

                        float minX = voxelAABB.getMinX();
                        float maxX = voxelAABB.getMaxX();
                        float minY = voxelAABB.getMinY();
                        float maxY = voxelAABB.getMaxY();
                        float minZ = voxelAABB.getMinZ();
                        float maxZ = voxelAABB.getMaxZ();

                        VoxelFaceBuilder faceBuilder = this.faceBuilders.get(voxel.getRenderMode());

                        faceBuilder.createFaces(vertices, indices, voxelWorld, voxelChunk, voxel, x, y, z,
                                minX, minY, minZ, maxX, maxY, maxZ);
                    }
                }
            }
        }

        createTangents(vertices, indices);

        mesh.setMeshData(vertices, indices);
        mesh.loadMeshData();

        return vertices.size() > 0;
    }

    /**
     * Creates the tangents for each mesh vertex.
     * */
    private void createTangents(List<ChunkMeshVertex> vertices, List<Integer> indices) {
        for (int i = 0; i < indices.size(); i += 3) {
            ChunkMeshVertex v0 = vertices.get(indices.get(i));
            ChunkMeshVertex v1 = vertices.get(indices.get(i + 1));
            ChunkMeshVertex v2 = vertices.get(indices.get(i + 2));

            Vector3f edge1 = new Vector3f(v1.vertex.x, v1.vertex.y, v1.vertex.z).sub(v0.vertex.x, v0.vertex.y, v0.vertex.z);
            Vector3f edge2 = new Vector3f(v2.vertex.x, v2.vertex.y, v2.vertex.z).sub(v0.vertex.x, v0.vertex.y, v0.vertex.z);

            float deltaU1 = v1.uv.x - v0.uv.x;
            float deltaV1 = v1.uv.y - v0.uv.y;
            float deltaU2 = v2.uv.x - v0.uv.x;
            float deltaV2 = v2.uv.y - v0.uv.y;

            float f = 1F / (deltaU1 * deltaV2 - deltaU2 * deltaV1);

            Vector3f tangent = new Vector3f();
            tangent.x = f * (deltaV2 * edge1.x - deltaV1 * edge2.x);
            tangent.y = f * (deltaV2 * edge1.y - deltaV1 * edge2.y);
            tangent.z = f * (deltaV2 * edge1.z - deltaV1 * edge2.z);
            tangent.normalize();

            v0.tangent.add(tangent);
            v1.tangent.add(tangent);
            v2.tangent.add(tangent);
        }

        for (ChunkMeshVertex vertex : vertices) {
            vertex.tangent.normalize();
        }
    }

    private int calculateVertexLightForSmoothLighting(VoxelWorld voxelWorld, float worldX, float y, float worldZ,
                                                      VoxelFace face, ChunkMeshVertex vertex) {
        int totalLights = 4;
        int light0 = 0;
        int light1 = 0;
        int light2 = 0;
        int light3 = 0;

        float x = worldX + face.xDirection;
        y += face.yDirection;
        float z = worldZ + face.zDirection;

//        if (VoxelFace.FRONT.equals(face) || VoxelFace.BACK.equals(face)) {
//            light0 = voxelWorld.getChunks().getLightAtPosition(x, y, z);
//            light1 = voxelWorld.getChunks().getLightAtPosition(x + vertex.smoothLightingModifiers.x, y, z);
//            light2 = voxelWorld.getChunks().getLightAtPosition(x + vertex.smoothLightingModifiers.x, y + vertex.smoothLightingModifiers.y, z);
//            light3 = voxelWorld.getChunks().getLightAtPosition(x, y + vertex.smoothLightingModifiers.y, z);
//        }  else if (VoxelFace.TOP.equals(face) || VoxelFace.BOTTOM.equals(face)) {
//            light0 = voxelWorld.getChunks().getLightAtPosition(x, y, z + vertex.smoothLightingModifiers.z);
//            light1 = voxelWorld.getChunks().getLightAtPosition(x + vertex.smoothLightingModifiers.x, y, z + vertex.smoothLightingModifiers.z);
//            light2 = voxelWorld.getChunks().getLightAtPosition(x + vertex.smoothLightingModifiers.x, y, z);
//            light3 = voxelWorld.getChunks().getLightAtPosition(x, y, z);
//        } else if (VoxelFace.LEFT.equals(face) || VoxelFace.RIGHT.equals(face)) {
//            light0 = voxelWorld.getChunks().getLightAtPosition(x, y, z + vertex.smoothLightingModifiers.z);
//            light1 = voxelWorld.getChunks().getLightAtPosition(x, y, z + vertex.smoothLightingModifiers.z);
//            light2 = voxelWorld.getChunks().getLightAtPosition(x, y + vertex.smoothLightingModifiers.y, z);
//            light3 = voxelWorld.getChunks().getLightAtPosition(x, y + vertex.smoothLightingModifiers.y, z);
//        }


        if (VoxelFace.TOP.equals(face)) {
            light0 = voxelWorld.getChunks().getLightAtPosition(x, y, z + vertex.smoothLightingModifiers.z);
            light1 = voxelWorld.getChunks().getLightAtPosition(x + vertex.smoothLightingModifiers.x, y, z + vertex.smoothLightingModifiers.z);
            light2 = voxelWorld.getChunks().getLightAtPosition(x + vertex.smoothLightingModifiers.x, y, z);
            light3 = voxelWorld.getChunks().getLightAtPosition(x, y, z);
        }

        if (light0 == 0) totalLights --;
        if (light1 == 0) totalLights --;
        if (light2 == 0) totalLights --;
        if (light3 == 0) totalLights --;

        if (totalLights == 0)
            return ZERO_LIGHT;

        return LightUtils.average(totalLights, light0, light1, light2, light3);
    }


    /**
     * Creates each visible face of each voxel.
     * */
    private void createVoxelFaces(List<ChunkMeshVertex> vertices, List<Integer> indices,
                                  VoxelWorld voxelWorld, VoxelChunk voxelChunk, Voxel voxel,
                                  int x, int y, int z,
                                  float minX, float minY, float minZ,
                                  float maxX, float maxY, float maxZ) {
//        Voxel voxel = voxelRegistry.getVoxel(voxelChunk.getVoxel(x, y, z));

        int index = vertices.size();

        for (VoxelFace face : VoxelFace.values()) {
            float worldX = voxelChunk.chunkPos.getWorldX() + x;
            float worldZ = voxelChunk.chunkPos.getWorldZ() + z;
            if (shouldRenderFace(voxelWorld, voxelChunk, voxel, x, y, z, face)) {
                int light = voxelWorld.getChunks().getLightFacingPosition(worldX, y, worldZ, face);

                ChunkMeshVertex v0 = new ChunkMeshVertex();
                ChunkMeshVertex v1 = new ChunkMeshVertex();
                ChunkMeshVertex v2 = new ChunkMeshVertex();
                ChunkMeshVertex v3 = new ChunkMeshVertex();

                VoxelFace.createPositions(face, v0, v1, v2, v3, minX, minY, minZ, maxX, maxY, maxZ, light);

//                v0.vertex.w = calculateVertexLightForSmoothLighting(voxelWorld, worldX, y, worldZ, face, v0);
//                v1.vertex.w = calculateVertexLightForSmoothLighting(voxelWorld, worldX, y, worldZ, face, v1);
//                v2.vertex.w = calculateVertexLightForSmoothLighting(voxelWorld, worldX, y, worldZ, face, v2);
//                v3.vertex.w = calculateVertexLightForSmoothLighting(voxelWorld, worldX, y, worldZ, face, v3);

                VoxelFace.createNormals(face, v0, v1, v2, v3);

                Vector4f textureCoordinates = voxelTexturePack.getTextureCoordinates(voxel, face);
                VoxelFace.createFaceUVs(textureCoordinates, v0, v1, v2, v3);

                vertices.add(v0);
                vertices.add(v1);
                vertices.add(v2);
                vertices.add(v3);

                indices.add(index);
                indices.add(index + 1);
                indices.add(index + 2);
                indices.add(index + 2);
                indices.add(index + 3);
                indices.add(index);
                index += 4;
            }
        }
    }

    private void createFlowerFaces(List<ChunkMeshVertex> vertices, List<Integer> indices,
                                  VoxelWorld voxelWorld, VoxelChunk voxelChunk, Voxel voxel,
                                  int x, int y, int z,
                                  float minX, float minY, float minZ,
                                  float maxX, float maxY, float maxZ) {
        float worldX = voxelChunk.chunkPos.getWorldX() + x;
        float worldZ = voxelChunk.chunkPos.getWorldZ() + z;
//        Voxel voxel = voxelRegistry.getVoxel(voxelChunk.getVoxel(x, y, z));
        int index = vertices.size();
        int light = voxelWorld.getChunks().getLightAtPosition(worldX, y, worldZ);

        VoxelFace face = VoxelFace.TOP;
        Vector3f normal = new Vector3f((float) face.xDirection, (float) face.yDirection, (float) face.zDirection);
        Vector4f textureCoordinates = voxelTexturePack.getTextureCoordinates(voxel, VoxelFace.TOP);

        // face 1
        ChunkMeshVertex v0 = new ChunkMeshVertex();
        ChunkMeshVertex v1 = new ChunkMeshVertex();
        ChunkMeshVertex v2 = new ChunkMeshVertex();
        ChunkMeshVertex v3 = new ChunkMeshVertex();

        v0.vertex = new Vector4f(minX, minY, maxZ, light);
        v1.vertex = new Vector4f(maxX, minY, minZ, light);
        v2.vertex = new Vector4f(maxX, maxY, minZ, light);
        v3.vertex = new Vector4f(minX, maxY, maxZ, light);

        v0.normal = new Vector3f(normal);
        v1.normal = new Vector3f(normal);
        v2.normal = new Vector3f(normal);
        v3.normal = new Vector3f(normal);

        VoxelFace.createFaceUVs(textureCoordinates, v0, v1, v2, v3);

        vertices.add(v0);
        vertices.add(v1);
        vertices.add(v2);
        vertices.add(v3);

        indices.add(index);
        indices.add(index + 1);
        indices.add(index + 2);
        indices.add(index + 2);
        indices.add(index + 3);
        indices.add(index);
        index += 4;


        // face 2
        v0 = new ChunkMeshVertex();
        v1 = new ChunkMeshVertex();
        v2 = new ChunkMeshVertex();
        v3 = new ChunkMeshVertex();

        v0.vertex = new Vector4f(minX, minY, minZ, light);
        v1.vertex = new Vector4f(maxX, minY, maxZ, light);
        v2.vertex = new Vector4f(maxX, maxY, maxZ, light);
        v3.vertex = new Vector4f(minX, maxY, minZ, light);

        v0.normal = new Vector3f(normal);
        v1.normal = new Vector3f(normal);
        v2.normal = new Vector3f(normal);
        v3.normal = new Vector3f(normal);

        VoxelFace.createFaceUVs(textureCoordinates, v0, v1, v2, v3);

        vertices.add(v0);
        vertices.add(v1);
        vertices.add(v2);
        vertices.add(v3);

        indices.add(index);
        indices.add(index + 1);
        indices.add(index + 2);
        indices.add(index + 2);
        indices.add(index + 3);
        indices.add(index);
        index += 4;

        // face 3
        v0 = new ChunkMeshVertex();
        v1 = new ChunkMeshVertex();
        v2 = new ChunkMeshVertex();
        v3 = new ChunkMeshVertex();

        v0.vertex = new Vector4f(maxX, minY, minZ, light);
        v1.vertex = new Vector4f(minX, minY, maxZ, light);
        v2.vertex = new Vector4f(minX, maxY, maxZ, light);
        v3.vertex = new Vector4f(maxX, maxY, minZ, light);

        v0.normal = new Vector3f(normal);
        v1.normal = new Vector3f(normal);
        v2.normal = new Vector3f(normal);
        v3.normal = new Vector3f(normal);

        VoxelFace.createFaceUVs(textureCoordinates, v0, v1, v2, v3);

        vertices.add(v0);
        vertices.add(v1);
        vertices.add(v2);
        vertices.add(v3);

        indices.add(index);
        indices.add(index + 1);
        indices.add(index + 2);
        indices.add(index + 2);
        indices.add(index + 3);
        indices.add(index);
        index += 4;

        // face 4
        v0 = new ChunkMeshVertex();
        v1 = new ChunkMeshVertex();
        v2 = new ChunkMeshVertex();
        v3 = new ChunkMeshVertex();

        v0.vertex = new Vector4f(maxX, minY, maxZ, light);
        v1.vertex = new Vector4f(minX, minY, minZ, light);
        v2.vertex = new Vector4f(minX, maxY, minZ, light);
        v3.vertex = new Vector4f(maxX, maxY, maxZ, light);

        v0.normal = new Vector3f(normal);
        v1.normal = new Vector3f(normal);
        v2.normal = new Vector3f(normal);
        v3.normal = new Vector3f(normal);

        VoxelFace.createFaceUVs(textureCoordinates, v0, v1, v2, v3);

        vertices.add(v0);
        vertices.add(v1);
        vertices.add(v2);
        vertices.add(v3);

        indices.add(index);
        indices.add(index + 1);
        indices.add(index + 2);
        indices.add(index + 2);
        indices.add(index + 3);
        indices.add(index);
        index += 4;

    }

    /**
     * Determines if a provided voxel should render a provided face. This simply finds the adjacent voxel and invokes
     * the 'shouldRenderFace' function defined by each voxel.
     * */
    private boolean shouldRenderFace(VoxelWorld voxelWorld, VoxelChunk voxelChunk, Voxel voxel,
                                     int x, int y, int z, VoxelFace face) {
        Voxel adjacentVoxel;

        if (!voxelChunk.withinChunk(x, y, z, face)) {
            float realX = voxelChunk.chunkPos.getWorldX() + x;
            float realY = y;
            float realZ = voxelChunk.chunkPos.getWorldZ() + z;
            adjacentVoxel = voxelWorld.getChunks().getVoxelFacingPosition(realX, realY, realZ, face);
        } else {
            adjacentVoxel = voxelRegistry.getVoxel(voxelChunk.getVoxelFacingPosition(x, y, z, face));
        }

        return voxel.shouldRenderFace(adjacentVoxel, face);
    }

}
