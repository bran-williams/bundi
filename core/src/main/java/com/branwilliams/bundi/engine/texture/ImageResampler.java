package com.branwilliams.bundi.engine.texture;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Resizes 8-bit images on the CPU, e.g. to fit the fixed layer size of a {@link TextureArray}. Shrinking averages
 * every source pixel under each target pixel (a box filter); enlarging interpolates bilinearly. Sampling wraps at the
 * edges, which suits tiling textures.
 */
public final class ImageResampler {

    private ImageResampler() {}

    /**
     * Resizes an image to RGBA floats in the 0 to 1 range, 4 per pixel. Images with fewer channels are expanded:
     * one channel becomes gray, two become gray and alpha, three get an alpha of 1.
     * */
    public static float[] resizeToRgba(TextureData source, int width, int height) {
        int sourceWidth = source.getWidth();
        int sourceHeight = source.getHeight();
        float[] sourceRgba = toRgba(source);
        float[] result = new float[width * height * 4];

        float scaleX = (float) sourceWidth / width;
        float scaleY = (float) sourceHeight / height;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int out = (x + y * width) * 4;
                if (scaleX > 1F || scaleY > 1F) {
                    boxFilter(sourceRgba, sourceWidth, sourceHeight, x * scaleX, y * scaleY,
                            (x + 1) * scaleX, (y + 1) * scaleY, result, out);
                } else {
                    bilinear(sourceRgba, sourceWidth, sourceHeight, (x + 0.5F) * scaleX - 0.5F,
                            (y + 0.5F) * scaleY - 0.5F, result, out);
                }
            }
        }
        return result;
    }

    /**
     * Resizes an image into a new direct buffer of 8-bit RGBA. Free it with {@link MemoryUtil#memFree}.
     * */
    public static ByteBuffer resizeToRgba8(TextureData source, int width, int height) {
        return toRgba8(resizeToRgba(source, width, height));
    }

    /**
     * Packs RGBA floats (0 to 1) into a new direct buffer of 8-bit RGBA. Free it with {@link MemoryUtil#memFree}.
     * */
    public static ByteBuffer toRgba8(float[] rgba) {
        ByteBuffer buffer = MemoryUtil.memAlloc(rgba.length);
        for (float value : rgba) {
            buffer.put((byte) Math.round(Math.max(0F, Math.min(1F, value)) * 255F));
        }
        return buffer.flip();
    }

    private static float[] toRgba(TextureData source) {
        int width = source.getWidth();
        int height = source.getHeight();
        int channels = source.getChannels();
        ByteBuffer data = source.getData();
        float[] rgba = new float[width * height * 4];
        for (int i = 0; i < width * height; i++) {
            int in = i * channels;
            float r = (data.get(in) & 0xFF) / 255F;
            float g = channels > 2 ? (data.get(in + 1) & 0xFF) / 255F : r;
            float b = channels > 2 ? (data.get(in + 2) & 0xFF) / 255F : r;
            float a = channels == 4 ? (data.get(in + 3) & 0xFF) / 255F
                    : channels == 2 ? (data.get(in + 1) & 0xFF) / 255F : 1F;
            rgba[i * 4] = r;
            rgba[i * 4 + 1] = g;
            rgba[i * 4 + 2] = b;
            rgba[i * 4 + 3] = a;
        }
        return rgba;
    }

    private static void boxFilter(float[] source, int width, int height, float x0, float y0, float x1, float y1,
                                  float[] result, int out) {
        int startX = (int) Math.floor(x0);
        int startY = (int) Math.floor(y0);
        int endX = Math.max(startX + 1, (int) Math.ceil(x1));
        int endY = Math.max(startY + 1, (int) Math.ceil(y1));
        float r = 0F, g = 0F, b = 0F, a = 0F;
        int count = 0;
        for (int y = startY; y < endY; y++) {
            for (int x = startX; x < endX; x++) {
                int in = (Math.floorMod(x, width) + Math.floorMod(y, height) * width) * 4;
                r += source[in];
                g += source[in + 1];
                b += source[in + 2];
                a += source[in + 3];
                count++;
            }
        }
        result[out] = r / count;
        result[out + 1] = g / count;
        result[out + 2] = b / count;
        result[out + 3] = a / count;
    }

    private static void bilinear(float[] source, int width, int height, float x, float y, float[] result, int out) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        float fx = x - x0;
        float fy = y - y0;
        for (int c = 0; c < 4; c++) {
            float top = lerp(sample(source, width, height, x0, y0, c), sample(source, width, height, x0 + 1, y0, c),
                    fx);
            float bottom = lerp(sample(source, width, height, x0, y0 + 1, c),
                    sample(source, width, height, x0 + 1, y0 + 1, c), fx);
            result[out + c] = lerp(top, bottom, fy);
        }
    }

    private static float sample(float[] source, int width, int height, int x, int y, int channel) {
        return source[(Math.floorMod(x, width) + Math.floorMod(y, height) * width) * 4 + channel];
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
