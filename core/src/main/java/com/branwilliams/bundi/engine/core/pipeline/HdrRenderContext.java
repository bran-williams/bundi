package com.branwilliams.bundi.engine.core.pipeline;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.shader.HdrSceneBuffer;
import com.branwilliams.bundi.engine.shader.Projection;

/**
 * A render context with an {@link HdrSceneBuffer} sized to the window. Typical forward HDR pipeline:
 * <pre>
 * BeginHdrSceneRenderPass        // bind and clear the HDR buffer
 * ModularRenderPass (HDR output) // and any other scene passes
 * FullscreenSkyRenderPass        // optional: fill the background
 * ToneMappingRenderPass          // HDR buffer to the screen
 * ...                            // overlays drawn on the screen
 * </pre>
 */
public class HdrRenderContext extends RenderContext {

    private HdrSceneBuffer sceneBuffer;

    public HdrRenderContext(Projection projection) {
        super(projection);
    }

    @Override
    public void init(Engine engine, Window window) {
        super.init(engine, window);
        this.sceneBuffer = new HdrSceneBuffer(window.getWidth(), window.getHeight());
    }

    @Override
    public void windowResized(Window window, int width, int height) {
        super.windowResized(window, width, height);
        if (sceneBuffer != null) {
            sceneBuffer.destroy();
        }
        sceneBuffer = new HdrSceneBuffer(width, height);
    }

    public HdrSceneBuffer getSceneBuffer() {
        return sceneBuffer;
    }

    @Override
    public void destroy() {
        super.destroy();
        if (sceneBuffer != null) {
            sceneBuffer.destroy();
        }
    }
}
