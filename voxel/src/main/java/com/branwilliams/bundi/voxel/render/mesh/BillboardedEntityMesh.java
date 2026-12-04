package com.branwilliams.bundi.voxel.render.mesh;

import com.branwilliams.bundi.engine.core.Destructible;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.voxel.VoxelConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.stream.Collectors;

import static com.branwilliams.bundi.engine.util.MeshUtils.*;

public class BillboardedEntityMesh implements Destructible {

    private final Logger log = LoggerFactory.getLogger(getClass());

    private Mesh mesh;

    private List<ChunkMeshVertex> vertices;

    private List<Integer> indices;

    public BillboardedEntityMesh() {
    }

    public void initialize() {
        this.mesh = new Mesh();
        int vertexCount = 8 * 6;
        this.mesh.bind();
        this.mesh.setVertexFormat(VoxelConstants.CHUNK_VERTEX_FORMAT);
        this.mesh.initializeAttribute(0, 4, vertexCount * 4);
        this.mesh.initializeAttribute(1, 2, vertexCount * 2);
        this.mesh.initializeAttribute(2, 3, vertexCount * 3);
        this.mesh.initializeAttribute(3, 3, vertexCount * 3);
        this.mesh.unbind();
    }

    public void setMeshData(List<ChunkMeshVertex> vertices, List<Integer> indices) {
        this.vertices = vertices;
        this.indices = indices;
    }

    public void loadMeshData() {
        if (this.vertices == null || this.indices == null) {
            log.info("Unable to load billboarded entity mesh data: No vertices or indices set.");
            return;
        }

        this.mesh.bind();
        this.mesh.storeAttribute(0,
                toArray4f(vertices.stream().map((v) -> v.vertex).collect(Collectors.toList())),
                VoxelConstants.POS_LIGHT.getSize());
        this.mesh.storeAttribute(1,
                toArray2f(vertices.stream().map((v) -> v.uv).collect(Collectors.toList())),
                VertexElements.UV.getSize());
        this.mesh.storeAttribute(2,
                toArray3f(vertices.stream().map((v) -> v.normal).collect(Collectors.toList())),
                VertexElements.NORMAL.getSize());
        this.mesh.storeAttribute(3,
                toArray3f(vertices.stream().map((v) -> v.tangent).collect(Collectors.toList())),
                VertexElements.TANGENT.getSize());
        this.mesh.storeIndices(toArrayi(indices));
        this.mesh.unbind();

        this.vertices = null;
        this.indices = null;
    }

    @Override
    public void destroy() {
        if (this.mesh != null) {
            this.mesh.destroy();
        }
    }
}
