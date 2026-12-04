package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.core.Destructible;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL30.GL_RGBA16F;

/**
 * A {@link WakeField} on the GPU, for the water shaders: a {@link WakeField#SIZE} squared RGBA texture of the
 * surface's slopes (dh/dx, dh/dz), height and foam ({@link WakeField#writeTexels}), re-uploaded when the field changes.
 */
public final class WakeTexture implements Destructible {

    private final int texture;

    private final float[] texels = new float[WakeField.SIZE * WakeField.SIZE * 4];

    private final FloatBuffer buffer = MemoryUtil.memAllocFloat(texels.length);

    private long uploadedVersion = -1;

    public WakeTexture() {
        texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, WakeField.SIZE, WakeField.SIZE, 0, GL_RGBA, GL_FLOAT,
                (FloatBuffer) null);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glBindTexture(GL_TEXTURE_2D, 0);
    }

    /**
     * Uploads the field if it changed since the last upload.
     * */
    public void update(WakeField field) {
        if (field.getVersion() == uploadedVersion) {
            return;
        }
        uploadedVersion = field.getVersion();
        field.writeTexels(texels);
        buffer.clear();
        buffer.put(texels).flip();
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WakeField.SIZE, WakeField.SIZE, GL_RGBA, GL_FLOAT, buffer);
        glBindTexture(GL_TEXTURE_2D, 0);
    }

    /**
     * Binds the texture to the active texture unit.
     * */
    public void bind() {
        glBindTexture(GL_TEXTURE_2D, texture);
    }

    @Override
    public void destroy() {
        glDeleteTextures(texture);
        MemoryUtil.memFree(buffer);
    }
}
