package com.branwilliams.bundi.engine.texture;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE;
import static org.lwjgl.opengl.GL12.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL21.GL_SRGB8_ALPHA8;

/**
 * Created by Brandon Williams on 1/4/2018.
 */
public class CubeMapTexture extends Texture {

    public CubeMapTexture(int width, int height, TextureData... textureData) {
        this(width, height, false, null, textureData);
    }

    public CubeMapTexture(int width, int height, CubeMapPosition[] positions, TextureData... textureData) {
        this(width, height, false, positions, textureData);
    }

    /**
     * @param srgb True to store the faces as sRGB, so sampling returns linear color.
     * */
    public CubeMapTexture(int width, int height, boolean srgb, CubeMapPosition[] positions,
                          TextureData... textureData) {
        super(GL_TEXTURE_CUBE_MAP);

        if (textureData == null) {
            destroy();
            throw new NullPointerException("image data cannot be null!");
        }

        if (positions == null)
            positions = CubeMapPosition.values();

        //glActiveTexture(GL_TEXTURE0);
        bind();

        int internalFormat = srgb ? GL_SRGB8_ALPHA8 : GL_RGBA8;
        setInternalFormat(internalFormat);
        for (int i = 0; i < textureData.length; i++) {
            glTexImage2D(positions[i].glTarget, 0, internalFormat, width, height, 0, textureData[i].getFormat(),
                    GL_UNSIGNED_BYTE, textureData[i].getData());
        }
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_BASE_LEVEL, 0);
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAX_LEVEL, 0);
        unbind(this);
    }

    /**
     * These values represent the faces of a cubemap. The OpenGL target is provided for each face.
     * */
    public enum CubeMapPosition {
        RIGHT_FACE(GL_TEXTURE_CUBE_MAP_POSITIVE_X),
        LEFT_FACE(GL_TEXTURE_CUBE_MAP_NEGATIVE_X),
        TOP_FACE(GL_TEXTURE_CUBE_MAP_POSITIVE_Y),
        BOTTOM_FACE(GL_TEXTURE_CUBE_MAP_NEGATIVE_Y),
        FRONT_FACE(GL_TEXTURE_CUBE_MAP_POSITIVE_Z),
        BACK_FACE(GL_TEXTURE_CUBE_MAP_NEGATIVE_Z);

        /**
         * The OpenGl texture target parameter. <br/>
         * <pre>
         *     +--------------------------------+--------------------------------+--------------------------------+--------------------------------+--------------------------------+--------------------------------+--------------------------------+
         *     | CubeMapTexture.CubeMapPosition |           RIGHT_FACE           |           LEFT_FACE            |            TOP_FACE            |          BOTTOM_FACE           |           FRONT_FACE           |           BACK_FACE            |
         *     +--------------------------------+--------------------------------+--------------------------------+--------------------------------+--------------------------------+--------------------------------+--------------------------------+\
         *     | coresponding texture target   | GL_TEXTURE_CUBE_MAP_POSITIVE_X | GL_TEXTURE_CUBE_MAP_NEGATIVE_X | GL_TEXTURE_CUBE_MAP_POSITIVE_Y | GL_TEXTURE_CUBE_MAP_NEGATIVE_Y | GL_TEXTURE_CUBE_MAP_POSITIVE_Z | GL_TEXTURE_CUBE_MAP_NEGATIVE_Z |
         *     +--------------------------------+--------------------------------+--------------------------------+--------------------------------+--------------------------------+--------------------------------+--------------------------------+
         * </pre>
         * */
        public final int glTarget;

        CubeMapPosition(int glTarget) {
            this.glTarget = glTarget;
        }
    }
}
