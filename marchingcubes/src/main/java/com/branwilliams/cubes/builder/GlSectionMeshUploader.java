package com.branwilliams.cubes.builder;

import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.cubes.terrain.TerrainVertexElements;
import com.branwilliams.cubes.water.WaterMeshData;
import com.branwilliams.cubes.water.WaterVertexElements;
import com.branwilliams.cubes.world.TerrainSection;

import static org.lwjgl.opengl.GL15.GL_DYNAMIC_DRAW;

/**
 * Uploads section meshes (terrain and water) into pooled GL meshes ({@link SectionMeshPool}).
 */
public class GlSectionMeshUploader implements SectionMeshUploader {

    private final VertexFormat<VertexElement> vertexFormat = TerrainVertexElements.TERRAIN_FORMAT;

    private final SectionMeshPool pool = new SectionMeshPool(vertexFormat);

    private final SectionMeshPool waterPool = new SectionMeshPool(WaterVertexElements.WATER_FORMAT);

    @Override
    public long upload(TerrainSection section, SectionMeshData data) {
        if (data.isEmpty()) {
            releaseTerrain(section);
            return 0;
        }
        Mesh mesh = section.getMesh();
        if (mesh == null) {
            mesh = pool.acquire();
        }
        mesh.bind();
        store(mesh, vertexFormat, VertexElements.POSITION, data.positions());
        store(mesh, vertexFormat, VertexElements.NORMAL, data.normals());
        store(mesh, vertexFormat, TerrainVertexElements.MATERIAL_IDS, data.materialIds());
        store(mesh, vertexFormat, TerrainVertexElements.MATERIAL_WEIGHTS, data.materialWeights());
        if (data.lights() != null) {
            store(mesh, vertexFormat, TerrainVertexElements.LIGHT, data.lights());
        } else {
            // The format always has the attribute; without baked light, every vertex is under open sky.
            float[] fullSky = new float[data.vertexCount() * 4];
            for (int v = 0; v < data.vertexCount(); v++) {
                fullSky[v * 4] = 1F;
            }
            store(mesh, vertexFormat, TerrainVertexElements.LIGHT, fullSky);
        }
        if (data.indices() != null) {
            mesh.storeIndices(data.indices(), GL_DYNAMIC_DRAW);
        }
        mesh.setVertexCount(data.vertexCount());
        mesh.unbind();
        section.setMesh(mesh);
        return data.byteSize();
    }

    @Override
    public long uploadWater(TerrainSection section, WaterMeshData data) {
        if (data.isEmpty()) {
            releaseWater(section);
            return 0;
        }
        Mesh mesh = section.getWaterMesh();
        if (mesh == null) {
            mesh = waterPool.acquire();
        }
        VertexFormat<VertexElement> format = WaterVertexElements.WATER_FORMAT;
        mesh.bind();
        store(mesh, format, VertexElements.POSITION, data.positions());
        store(mesh, format, VertexElements.NORMAL, data.normals());
        store(mesh, format, TerrainVertexElements.LIGHT, data.lights());
        store(mesh, format, WaterVertexElements.FLOW, data.flows());
        store(mesh, format, WaterVertexElements.STREAM, data.streams());
        mesh.storeIndices(data.indices(), GL_DYNAMIC_DRAW);
        mesh.setVertexCount(data.vertexCount());
        mesh.unbind();
        section.setWaterMesh(mesh);
        return data.byteSize();
    }

    private static void store(Mesh mesh, VertexFormat<VertexElement> format, VertexElement element,
                              float[] values) {
        mesh.storeAttribute(format.getElementIndex(element), values, element.getSize(), GL_DYNAMIC_DRAW);
    }

    @Override
    public void release(TerrainSection section) {
        releaseTerrain(section);
        releaseWater(section);
    }

    private void releaseTerrain(TerrainSection section) {
        Mesh mesh = section.getMesh();
        if (mesh != null) {
            section.setMesh(null);
            pool.release(mesh);
        }
    }

    private void releaseWater(TerrainSection section) {
        Mesh mesh = section.getWaterMesh();
        if (mesh != null) {
            section.setWaterMesh(null);
            waterPool.release(mesh);
        }
    }

    public SectionMeshPool getPool() {
        return pool;
    }

    @Override
    public void destroy() {
        pool.destroy();
        waterPool.destroy();
    }
}
