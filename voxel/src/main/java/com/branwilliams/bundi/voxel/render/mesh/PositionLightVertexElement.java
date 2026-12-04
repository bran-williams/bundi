package com.branwilliams.bundi.voxel.render.mesh;

import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;

/**
 * This {@link VertexElement} is a vec4 with a 3d position in the xyz and a 'light' value in the w.
 * This light value is a 16 bit light value with this format:
 * <pre>
 *     hex: 0xFFFF
 *     binary: SSSS RRRR GGGG BBBB
 *     S - sunlight value from 0 ~ 15
 *     R - red light value from 0 ~ 15
 *     G - green light value from 0 ~ 15
 *     B - blue light value from 0 ~ 15
 * </pre>
 */
public class PositionLightVertexElement implements VertexElement {

    @Override
    public int getSize() {
        return 4;
    }

    @Override
    public String getType() {
        return "vec4";
    }

    @Override
    public String getVariableName() {
        return "pos";
    }
}
