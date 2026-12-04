package com.branwilliams.bundi.engine.shader;

import com.branwilliams.bundi.engine.texture.Texture;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL30.GL_FRAMEBUFFER;

/**
 * A frame buffer with a 16-bit floating point color texture for linear HDR radiance, and a depth texture. Forward
 * scenes render into it and a {@link com.branwilliams.bundi.engine.core.pipeline.passes.ToneMappingRenderPass}
 * writes the result to the screen.
 */
public class HdrSceneBuffer extends FrameBufferObject {

    private static final int COLOR_ATTACHMENT = 0;

    private final Texture color;

    private final Texture depth;

    public HdrSceneBuffer(int width, int height) {
        super(width, height);
        this.bind();

        this.color = new Texture((ByteBuffer) null, width, height, false, Texture.TextureType.COLOR16F);
        this.color.bind();
        this.color.nearestFilter();
        this.bindTexture(color, GL_FRAMEBUFFER, COLOR_ATTACHMENT);

        this.depth = new Texture((ByteBuffer) null, width, height, false, Texture.TextureType.DEPTH_COMPONENT);
        this.depth.bind();
        this.depth.nearestFilter();
        this.bindDepthTexture(depth, GL_FRAMEBUFFER);

        Texture.unbind(depth);
        Texture.unbind();

        drawBuffers(COLOR_ATTACHMENT);
        this.checkStatus();
        FrameBufferObject.unbind();
    }

    public Texture getColor() {
        return color;
    }

    public Texture getDepth() {
        return depth;
    }

    @Override
    public void destroy() {
        super.destroy();
        color.destroy();
        depth.destroy();
    }
}
