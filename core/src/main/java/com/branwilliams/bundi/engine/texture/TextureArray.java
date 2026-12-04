package com.branwilliams.bundi.engine.texture;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.glTexImage3D;
import static org.lwjgl.opengl.GL12.glTexSubImage3D;
import static org.lwjgl.opengl.GL30.GL_TEXTURE_2D_ARRAY;
import static org.lwjgl.opengl.GL30.glGenerateMipmap;

/**
 * A 2D array texture: many same-sized layers sampled with {@code texture(sampler2DArray, vec3(uv, layer))}. Unlike
 * an atlas, each layer wraps and mipmaps on its own, so it suits tiling textures such as terrain materials.
 * <br/><br/>
 * Every layer has the texture's width and height; resize images to fit before uploading (see
 * {@link ImageResampler}).
 */
public class TextureArray extends Texture {

    private final int width;

    private final int height;

    private final int layers;

    /**
     * Allocates storage for the layers. Upload each with {@link #uploadLayer}, then call {@link #finish}.
     *
     * @param format The storage format, e.g. {@link TextureType#SRGB_ALPHA} for colors or
     *               {@link TextureType#COLOR} for data. Layers are uploaded as 8-bit RGBA.
     * */
    public TextureArray(int width, int height, int layers, TextureType format) {
        super(GL_TEXTURE_2D_ARRAY);
        if (width <= 0 || height <= 0 || layers <= 0) {
            throw new IllegalArgumentException(String.format("Invalid texture array size %dx%dx%d", width, height,
                    layers));
        }
        this.width = width;
        this.height = height;
        this.layers = layers;

        bind();
        glTexImage3D(GL_TEXTURE_2D_ARRAY, 0, format.glInternalFormat, width, height, layers, 0, GL_RGBA,
                GL_UNSIGNED_BYTE, (ByteBuffer) null);
        setInternalFormat(format.glInternalFormat);
        unbind(this);
    }

    /**
     * Uploads one layer of 8-bit RGBA pixels, width * height * 4 bytes.
     * */
    public void uploadLayer(int layer, ByteBuffer rgba) {
        if (layer < 0 || layer >= layers) {
            throw new IndexOutOfBoundsException("Layer " + layer + " of " + layers);
        }
        if (rgba.remaining() != width * height * 4) {
            throw new IllegalArgumentException(String.format("Layer data must be %dx%d RGBA (%d bytes), got %d",
                    width, height, width * height * 4, rgba.remaining()));
        }
        bind();
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
        glTexSubImage3D(GL_TEXTURE_2D_ARRAY, 0, 0, 0, layer, width, height, 1, GL_RGBA, GL_UNSIGNED_BYTE, rgba);
        unbind(this);
    }

    /**
     * Generates mipmaps and sets trilinear filtering with repeating wrap, for tiling textures.
     * */
    public void finish() {
        bind();
        glGenerateMipmap(GL_TEXTURE_2D_ARRAY);
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_S, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_T, GL_REPEAT);
        unbind(this);
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getLayers() {
        return layers;
    }
}
