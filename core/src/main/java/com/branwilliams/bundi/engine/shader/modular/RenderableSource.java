package com.branwilliams.bundi.engine.shader.modular;

import java.util.function.Consumer;

/**
 * Supplies a {@link ModularRenderPass} with what to draw. The pass visits each source once per render, in the order
 * the sources were added; within a shader variant, renderables are drawn in the order their source visits them, so a
 * source may sort front to back.
 */
@FunctionalInterface
public interface RenderableSource {

    /**
     * Visits everything this source wants drawn this frame. Called once per render, on the render thread.
     * */
    void forEach(Consumer<? super Renderable> visitor);
}
