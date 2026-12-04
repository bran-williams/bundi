package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.cubes.terrain.TerrainVertexElements;

/**
 * Vertex attributes of water meshes.
 */
public enum WaterVertexElements implements VertexElement {
    /**
     * x, y: the water's velocity across the surface (x and z), in cells per second, from the simulation.
     * z: how much it is falling, 0 to 1. w: how hard falling water is landing here, 0 to 1.
     * */
    FLOW("vec4", "waterFlow", 4, false),
    /**
     * x: how far the water here has fallen, in cells (0 where it isn't falling), so a fall speeds up on its way
     * down. y: how much it carries, 0 to 1 of a cell per point. z: for a sheet on the terrain, how much of the ground
     * around is covered, 0 to 1 (its edges fade out). w: 1 for a sheet on the terrain, 0 for a level or a stream.
     * */
    STREAM("vec4", "waterStream", 4, false);

    /** The vertex format of water meshes: position, normal, baked light, flow, stream. */
    public static final VertexFormat<VertexElement> WATER_FORMAT = new VertexFormat<>(VertexElements.POSITION,
            VertexElements.NORMAL, TerrainVertexElements.LIGHT, FLOW, STREAM);

    private final String type;

    private final String variableName;

    private final int size;

    private final boolean flat;

    WaterVertexElements(String type, String variableName, int size, boolean flat) {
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
