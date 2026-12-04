package com.branwilliams.bundi.engine.core.pipeline.passes;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;

import java.util.function.Supplier;

import static org.lwjgl.opengl.GL11.*;

/**
 * @author Brandon
 * @since June 14, 2019
 */
public class DisableWireframeRenderPass<CurrentContext extends RenderContext> extends RenderPass<CurrentContext> {

    private final Supplier<Boolean> wireframe;

    public DisableWireframeRenderPass(Supplier<Boolean> wireframe) {
        this.wireframe = wireframe;
    }

    @Override
    public void init(CurrentContext renderContext, Engine engine, Window window) throws InitializationException {

    }

    @Override
    public void render(CurrentContext renderContext, Engine engine, Window window, double deltaTime) {
        if (wireframe.get())
            glPolygonMode(GL_FRONT_AND_BACK, GL_FILL);
    }
}
