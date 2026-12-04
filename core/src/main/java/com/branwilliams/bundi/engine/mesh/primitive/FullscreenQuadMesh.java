package com.branwilliams.bundi.engine.mesh.primitive;

import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;

/**
 * A quad covering the whole screen in normalized device coordinates, with 2D positions at attribute 0. Used by
 * full-screen passes, whose vertex shaders derive texture coordinates from the positions.
 */
public class FullscreenQuadMesh extends Mesh {

    public FullscreenQuadMesh() {
        super();
        this.bind();
        this.storeAttribute(0, new float[] {
                -1F, 1F,
                1F, 1F,
                -1F, -1F,
                1F, -1F,
        }, 2);
        this.storeIndices(new int[] { 0, 2, 1, 1, 2, 3 });
        this.setVertexFormat(VertexFormat.POSITION_2D);
        this.unbind();
    }
}
