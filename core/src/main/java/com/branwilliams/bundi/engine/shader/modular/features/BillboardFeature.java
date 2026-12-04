package com.branwilliams.bundi.engine.shader.modular.features;

import com.branwilliams.bundi.engine.shader.modular.ShaderBuildContext;
import com.branwilliams.bundi.engine.shader.modular.ShaderFeature;
import com.branwilliams.bundi.engine.shader.modular.Slot;
import com.branwilliams.bundi.engine.util.IOUtils;

/**
 * Rotates quads to face the camera, keeping the model's X and Y scale.
 */
public class BillboardFeature implements ShaderFeature {

    private static final String BILLBOARD_SNIPPET = ShaderBuildContext.LIBRARY + "billboard.vert.glsl";

    @Override
    public String key() {
        return "billboard";
    }

    @Override
    public void contribute(ShaderBuildContext ctx) {
        ctx.snippet(Slot.VERTEX_MAIN, 0, IOUtils.readResource(BILLBOARD_SNIPPET, null));
    }
}
