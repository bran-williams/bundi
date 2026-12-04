package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.shader.FrameBufferObject;
import com.branwilliams.bundi.engine.shader.HdrSceneBuffer;
import com.branwilliams.bundi.engine.texture.Texture;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL30.*;

/**
 * A copy of the HDR scene's color and depth, taken after the opaque geometry, which the water samples for refraction
 * and thickness (it can't read the buffer it draws into).
 */
public final class SceneCopyBuffer extends FrameBufferObject {

    private final Texture color;

    private final Texture depth;

    public SceneCopyBuffer(int width, int height) {
        super(width, height);
        bind();
        color = new Texture((ByteBuffer) null, width, height, false, Texture.TextureType.COLOR16F);
        color.bind();
        color.linearFilter(false);
        color.clampToEdges();
        bindTexture(color, GL_FRAMEBUFFER, 0);
        depth = new Texture((ByteBuffer) null, width, height, false, Texture.TextureType.DEPTH_COMPONENT);
        depth.bind();
        depth.nearestFilter();
        depth.clampToEdges();
        bindDepthTexture(depth, GL_FRAMEBUFFER);
        Texture.unbind(depth);
        Texture.unbind();
        drawBuffers(0);
        checkStatus();
        FrameBufferObject.unbind();
    }

    /**
     * Copies the scene's color and depth, then binds the scene again for drawing.
     *
     * @param includeColor False to copy only the depth.
     * */
    public void copyFrom(HdrSceneBuffer scene, boolean includeColor) {
        scene.bindForRead();
        bindForDraw();
        int mask = GL_DEPTH_BUFFER_BIT | (includeColor ? GL_COLOR_BUFFER_BIT : 0);
        glBlitFramebuffer(0, 0, getWidth(), getHeight(), 0, 0, getWidth(), getHeight(), mask, GL_NEAREST);
        scene.bind();
    }

    public boolean matches(HdrSceneBuffer scene) {
        return scene.getWidth() == getWidth() && scene.getHeight() == getHeight();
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
