package com.branwilliams.cubes.builder;

import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.cubes.terrain.TerrainVertexElements;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import com.branwilliams.cubes.world.SectionField;
import com.branwilliams.cubes.world.TerrainSection;

/**
 * Builds section meshes with {@link MarchingCubesPolygonizer}, with the terrain material and light attributes (see
 * {@link TerrainVertexElements}).
 * <br/><br/>
 * Building is split in two so it can leave the main thread: {@link SectionField#capture} copies the section's points
 * on the main thread, and {@link #polygonize(SectionField)} turns them into arrays on any thread. Uploading the
 * arrays is the {@link SectionMeshUploader}'s job, on the main thread.
 * <br/><br/>
 * Positions are local to the section: its transform places them in the world, which keeps vertex data precise far
 * from the origin.
 */
public class MarchingCubesMeshBuilder {

    private final NormalMode normalMode;

    /** One scratch buffer per thread, reused between builds. */
    private final ThreadLocal<MeshData> scratch = ThreadLocal.withInitial(MeshData::new);

    /**
     * @param normalMode Flat (faceted) or gradient (smooth) normals.
     * */
    public MarchingCubesMeshBuilder(NormalMode normalMode) {
        this.normalMode = normalMode;
    }

    /**
     * Polygonizes a snapshot. Safe to call from any thread.
     * */
    public SectionMeshData polygonize(SectionField field) {
        MeshData mesh = MarchingCubesPolygonizer.polygonize(field::density, field::solidMaterial, field::light,
                0, field.getMinCellY(), 0, field.getCellsX(), field.getCellsY(), field.getCellsZ(),
                field.getCubeSize(), field.getIsoLevel(), normalMode, false, scratch.get());
        return toData(mesh);
    }

    /**
     * Captures and polygonizes a section on this thread.
     * */
    public SectionMeshData build(MarchingCubeWorld world, TerrainSection section) {
        return polygonize(SectionField.capture(world, section));
    }

    private static SectionMeshData toData(MeshData mesh) {
        return new SectionMeshData(mesh.copyPositions(), mesh.copyNormals(), mesh.copyMaterialIds(),
                mesh.copyMaterialWeights(), mesh.hasLight() ? mesh.copyLights() : null,
                mesh.isIndexed() ? mesh.copyIndices() : null, mesh.getVertexCount(), mesh.getTriangleCount());
    }

    public NormalMode getNormalMode() {
        return normalMode;
    }

    public static VertexFormat<VertexElement> getVertexFormat() {
        return TerrainVertexElements.TERRAIN_FORMAT;
    }
}
