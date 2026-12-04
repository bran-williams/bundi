package com.branwilliams.bundi.engine.texture;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.opengl.GL11.GL_RGB;
import static org.lwjgl.opengl.GL11.GL_RGBA;

public class ImageResamplerTest {

    private static TextureData image(int width, int height, int channels, int[] values) {
        TextureData data = new TextureData(width, height, channels, channels == 4 ? GL_RGBA : GL_RGB);
        ByteBuffer buffer = data.getData();
        for (int i = 0; i < values.length; i++) {
            buffer.put(i, (byte) values[i]);
        }
        return data;
    }

    @Test
    public void testShrinkingAveragesBlocks() {
        // A 4x2 grayscale-as-RGB image: two 2x2 blocks, 0 and 255.
        int[] pixels = new int[4 * 2 * 3];
        for (int y = 0; y < 2; y++) {
            for (int x = 0; x < 4; x++) {
                int value = x < 2 ? 0 : 255;
                for (int c = 0; c < 3; c++) {
                    pixels[(x + y * 4) * 3 + c] = value;
                }
            }
        }
        float[] result = ImageResampler.resizeToRgba(image(4, 2, 3, pixels), 2, 1);
        assertArrayEquals(new float[] {0F, 0F, 0F, 1F, 1F, 1F, 1F, 1F}, result, 1e-6F);
    }

    @Test
    public void testSameSizeIsUnchanged() {
        int[] pixels = {10, 20, 30, 40, 50, 60, 70, 80};
        float[] result = ImageResampler.resizeToRgba(image(2, 1, 4, pixels), 2, 1);
        for (int i = 0; i < pixels.length; i++) {
            assertEquals(pixels[i] / 255F, result[i], 1e-6F);
        }
    }

    @Test
    public void testEnlargingInterpolatesAndWraps() {
        // Two pixels, 0 and 255: enlarged to four, the samples blend and wrap around the edges.
        int[] pixels = {0, 0, 0, 255, 255, 255};
        float[] result = ImageResampler.resizeToRgba(image(2, 1, 3, pixels), 4, 1);
        float[] red = {result[0], result[4], result[8], result[12]};
        // Target pixel centers map to source x = -0.25, 0.25, 0.75, 1.25; the first and last wrap around.
        assertArrayEquals(new float[] {0.25F, 0.25F, 0.75F, 0.75F}, red, 1e-6F);
    }

    @Test
    public void testPacksToRgba8() {
        ByteBuffer packed = ImageResampler.toRgba8(new float[] {0F, 0.5F, 1F, 2F});
        try {
            assertEquals(4, packed.remaining());
            assertEquals(0, packed.get(0) & 0xFF);
            assertEquals(128, packed.get(1) & 0xFF);
            assertEquals(255, packed.get(2) & 0xFF);
            assertEquals(255, packed.get(3) & 0xFF, "values are clamped");
        } finally {
            org.lwjgl.system.MemoryUtil.memFree(packed);
        }
    }
}
