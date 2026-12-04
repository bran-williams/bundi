package com.branwilliams.cubes.terrain;

import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;

/**
 * Vertex attributes for terrain materials and baked light.
 */
public enum TerrainVertexElements implements VertexElement {
    /**
     * The three material ids of the vertex's triangle, as whole numbers. Not interpolated, so every fragment of the
     * triangle sees the same three.
     * */
    MATERIAL_IDS("vec3", "materialIds", 3, true),
    /**
     * A one-hot weight selecting the vertex's own material among the three. Interpolated across the triangle, it
     * becomes the blend factor of each material.
     * */
    MATERIAL_WEIGHTS("vec3", "materialWeights", 3, false),
    /**
     * Baked light at the vertex: sky, red, green and blue light levels, each scaled to 0..1. See
     * {@link BakedLightFeature}.
     * */
    LIGHT("vec4", "bakedLight", 4, false);

    /** The vertex format of terrain meshes. */
    public static final VertexFormat<VertexElement> TERRAIN_FORMAT = new VertexFormat<>(VertexElements.POSITION,
            VertexElements.NORMAL, MATERIAL_IDS, MATERIAL_WEIGHTS, LIGHT);

    private final String type;

    private final String variableName;

    private final int size;

    private final boolean flat;

    TerrainVertexElements(String type, String variableName, int size, boolean flat) {
        this.type = type;
        this.variableName = variableName;
        this.size = size;
        this.flat = flat;
    }

    @Override
    public int getSize() {
        return size;
    }

    @Override
    public String getType() {
        return type;
    }

    @Override
    public String getVariableName() {
        return variableName;
    }

    @Override
    public boolean isFlat() {
        return flat;
    }
}
