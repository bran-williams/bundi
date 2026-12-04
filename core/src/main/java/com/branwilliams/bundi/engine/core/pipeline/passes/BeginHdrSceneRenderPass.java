package com.branwilliams.bundi.engine.core.pipeline.passes;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.HdrRenderContext;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import org.joml.Vector3f;

import java.util.function.Supplier;

import static org.lwjgl.opengl.GL11.*;

/**
 * Binds the context's HDR scene buffer and clears it, so the following passes render into it.
 */
public class BeginHdrSceneRenderPass<CurrentContext extends HdrRenderContext> extends RenderPass<CurrentContext> {

    private final Supplier<Vector3f> clearColor;

    /**
     * @param clearColor The linear radiance the buffer is cleared to, i.e. the background where nothing is drawn.
     * */
    public BeginHdrSceneRenderPass(Supplier<Vector3f> clearColor) {
        this.clearColor = clearColor;
    }

    @Override
    public void init(CurrentContext renderContext, Engine engine, Window window) throws InitializationException {
    }

    @Override
    public void render(CurrentContext renderContext, Engine engine, Window window, double deltaTime) {
        renderContext.getSceneBuffer().bind();
        Vector3f color = clearColor.get();
        glClearColor(color.x, color.y, color.z, 1F);
        glDepthMask(true);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        glEnable(GL_DEPTH_TEST);
    }
}
