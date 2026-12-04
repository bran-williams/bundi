package com.branwilliams.cubes.water;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;

import java.nio.FloatBuffer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;

/**
 * Uploads a wake's texels (slopes, height, foam) and reads them back (needs an OpenGL context; skipped without one).
 */
public class WakeTextureTest {

    private static long window;

    @BeforeAll
    public static void createContext() {
        if (!glfwInit()) {
            return;
        }
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GL_TRUE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
        window = glfwCreateWindow(64, 64, "wake texture test", 0, 0);
        if (window != 0) {
            glfwMakeContextCurrent(window);
            GL.createCapabilities();
        }
    }

    @AfterAll
    public static void destroyContext() {
        if (window != 0) {
            glfwDestroyWindow(window);
            glfwTerminate();
        }
    }

    private static FloatBuffer readBack(WakeTexture texture) {
        FloatBuffer pixels = BufferUtils.createFloatBuffer(WakeField.SIZE * WakeField.SIZE * 4);
        texture.bind();
        glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_FLOAT, pixels);
        glBindTexture(GL_TEXTURE_2D, 0);
        return pixels;
    }

    @Test
    public void testHoldsTheFieldsTexels() {
        assumeTrue(window != 0, "No OpenGL context available");
        WakeField field = new WakeField();
        field.follow(0.0625F, 0.0625F, 5F);
        // Off-center, so rows and columns can't be confused.
        field.addImpulse(1.3F, -0.7F, 0.4F, -1F);
        field.addFoam(-0.8F, 0.5F, 0.3F, 0.8F);
        for (int i = 0; i < 30; i++) {
            field.step(1F / 60F);
        }
        float[] expected = new float[WakeField.SIZE * WakeField.SIZE * 4];
        field.writeTexels(expected);

        WakeTexture texture = new WakeTexture();
        try {
            texture.update(field);
            FloatBuffer pixels = readBack(texture);
            float largest = 0F;
            for (int i = 0; i < expected.length; i++) {
                largest = Math.max(largest, Math.abs(expected[i]));
                // Half floats: about three significant digits.
                assertEquals(expected[i], pixels.get(i), Math.abs(expected[i]) * 2e-3F + 1e-5F, "value " + i);
            }
            assertTrue(largest > 0.01F, "there were waves to upload: " + largest);
            assertEquals(GL_NO_ERROR, glGetError());

            // Unchanged, nothing is uploaded; changed, it is.
            long version = field.getVersion();
            texture.update(field);
            assertEquals(version, field.getVersion());
            field.step(1F / 60F);
            texture.update(field);
            field.writeTexels(expected);
            assertEquals(expected[(64 * WakeField.SIZE + 70) * 4], readBack(texture).get((64 * WakeField.SIZE + 70) * 4),
                    1e-3F);
        } finally {
            texture.destroy();
        }
    }
}
