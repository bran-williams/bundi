package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.cubes.terrain.TerrainVertexElements;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL14.GL_DEPTH_COMPONENT24;
import static org.lwjgl.opengl.GL30.*;
import static org.lwjgl.opengl.GL40.GL_PATCHES;
import static org.lwjgl.opengl.GL40.GL_PATCH_VERTICES;
import static org.lwjgl.opengl.GL40.glPatchParameteri;

/**
 * Draws a flat sheet of water from straight above with an orthographic camera and reads its depth back as heights:
 * the displaced program must raise the surface by the waves and the wake, the flat one must not. Needs OpenGL 4.0;
 * skipped without it.
 */
public class WaterDisplacementTest {

    private static final int SIZE = 128;

    /** The sheet: 8 x 8 one-unit cells at this height, the camera this far above it looking down. */
    private static final float SURFACE = 5F, SHEET = 8F, EYE = 20F;

    private static final float NEAR = 1F, FAR = 40F;

    private static final int WAKE_UNIT = 3;

    private static long window;

    private static int framebuffer, color, depth;

    private static Mesh sheet;

    @BeforeAll
    public static void createContext() {
        if (!glfwInit()) {
            return;
        }
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GL_TRUE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1);
        window = glfwCreateWindow(64, 64, "water displacement test", 0, 0);
        if (window == 0) {
            return;
        }
        glfwMakeContextCurrent(window);
        if (!GL.createCapabilities().OpenGL40) {
            glfwDestroyWindow(window);
            window = 0;
            return;
        }
        framebuffer = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        color = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, color);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, SIZE, SIZE, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0);
        depth = glGenRenderbuffers();
        glBindRenderbuffer(GL_RENDERBUFFER, depth);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, SIZE, SIZE);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth);
        assertEquals(GL_FRAMEBUFFER_COMPLETE, glCheckFramebufferStatus(GL_FRAMEBUFFER));
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        sheet = flatSheet();
    }

    @AfterAll
    public static void destroyContext() {
        if (window == 0) {
            return;
        }
        sheet.destroy();
        glDeleteFramebuffers(framebuffer);
        glDeleteTextures(color);
        glDeleteRenderbuffers(depth);
        glfwDestroyWindow(window);
        glfwTerminate();
    }

    /**
     * @return A flat sheet of water in the water's vertex format, from (0, 0) to (SHEET, SHEET), facing up.
     * */
    private static Mesh flatSheet() {
        VertexFormat<VertexElement> format = WaterVertexElements.WATER_FORMAT;
        int side = (int) SHEET + 1;
        float[] positions = new float[side * side * 3], normals = new float[side * side * 3];
        float[] lights = new float[side * side * 4], flows = new float[side * side * 4];
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) {
                int v = z * side + x;
                positions[v * 3] = x;
                positions[v * 3 + 1] = SURFACE;
                positions[v * 3 + 2] = z;
                normals[v * 3 + 1] = 1F;
                lights[v * 4] = 1F;
            }
        }
        int[] indices = new int[(side - 1) * (side - 1) * 6];
        int i = 0;
        for (int z = 0; z < side - 1; z++) {
            for (int x = 0; x < side - 1; x++) {
                int a = z * side + x, b = a + 1, c = a + side, d = c + 1;
                indices[i++] = a;
                indices[i++] = c;
                indices[i++] = b;
                indices[i++] = b;
                indices[i++] = c;
                indices[i++] = d;
            }
        }
        Mesh mesh = new Mesh();
        mesh.bind();
        mesh.storeAttribute(format.getElementIndex(VertexElements.POSITION), positions, 3);
        mesh.storeAttribute(format.getElementIndex(VertexElements.NORMAL), normals, 3);
        mesh.storeAttribute(format.getElementIndex(TerrainVertexElements.LIGHT), lights, 4);
        mesh.storeAttribute(format.getElementIndex(WaterVertexElements.FLOW), flows, 4);
        mesh.storeIndices(indices);
        mesh.setVertexCount(side * side);
        mesh.unbind();
        return mesh;
    }

    /**
     * Draws the sheet from above.
     *
     * @param wake The wake to raise the surface by, or null for none.
     * @return The surface's height at each pixel, rows along z, columns along x.
     * */
    private static float[] heights(ShaderProgram program, boolean patches, WakeField wake) {
        float middle = SHEET * 0.5F;
        Matrix4f projection = new Matrix4f().ortho(-middle, middle, -middle, middle, NEAR, FAR);
        // Looking down, with +z up the image so rows run along z.
        Matrix4f view = new Matrix4f().lookAt(middle, EYE, middle, middle, 0F, middle, 0F, 0F, -1F);

        WakeTexture texture = new WakeTexture();
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glViewport(0, 0, SIZE, SIZE);
        glClearColor(0F, 0F, 0F, 1F);
        glClearDepth(1.0);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        glEnable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);

        program.bind();
        program.setUniform("projectionMatrix", projection);
        program.setUniform("viewMatrix", view);
        program.setUniform("modelMatrix", new Matrix4f());
        // The level of detail follows this point, not the camera: just above the middle of the sheet, as when the
        // player's camera is close.
        program.setUniform("cameraPosition", new Vector3f(middle, SURFACE + 1F, middle));
        program.setUniform("time", 1.3F);
        program.setUniform("screenSize", new Vector2f(SIZE, SIZE));
        program.setUniform("nearPlane", NEAR);
        program.setUniform("farPlane", FAR);
        program.setUniform("wakeTexture", WAKE_UNIT);
        program.setUniform("wakeEnabled", wake != null ? 1F : 0F);
        if (wake != null) {
            texture.update(wake);
            program.setUniform("wakeArea", new Vector4f(wake.getOriginX(), wake.getOriginZ(), WakeField.getWorldSize(),
                    wake.getSurface()));
        }
        glActiveTexture(GL_TEXTURE0 + WAKE_UNIT);
        texture.bind();
        if (patches) {
            glPatchParameteri(GL_PATCH_VERTICES, 3);
            MeshRenderer.render(sheet, null, GL_PATCHES);
        } else {
            MeshRenderer.render(sheet, null);
        }
        ShaderProgram.unbind();
        glActiveTexture(GL_TEXTURE0);

        FloatBuffer depths = BufferUtils.createFloatBuffer(SIZE * SIZE);
        glReadPixels(0, 0, SIZE, SIZE, GL_DEPTH_COMPONENT, GL_FLOAT, depths);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        texture.destroy();
        assertEquals(GL_NO_ERROR, glGetError());

        float[] heights = new float[SIZE * SIZE];
        for (int i = 0; i < heights.length; i++) {
            // Orthographic: depth is linear in distance from the camera.
            heights[i] = EYE - (NEAR + depths.get(i) * (FAR - NEAR));
        }
        return heights;
    }

    /**
     * @return The pixel over a world position on the sheet.
     * */
    private static int pixel(float x, float z) {
        int column = Math.min(SIZE - 1, (int) (x / SHEET * SIZE));
        int row = Math.min(SIZE - 1, (int) (z / SHEET * SIZE));
        return row * SIZE + column;
    }

    @Test
    public void testFlatWaterStaysFlat() throws Throwable {
        assumeTrue(window != 0, "No OpenGL 4.0 context available");
        ShaderProgram flat = WaterShaders.surface();
        try {
            for (float height : heights(flat, false, null)) {
                assertEquals(SURFACE, height, 1e-3F);
            }
        } finally {
            flat.destroy();
        }
    }

    @Test
    public void testDisplacedWaterRisesAndFallsWithItsWaves() throws Throwable {
        assumeTrue(window != 0, "No OpenGL 4.0 context available");
        ShaderProgram displaced = WaterShaders.displacedSurface();
        try {
            float[] heights = heights(displaced, true, null);
            float low = Float.MAX_VALUE, high = -Float.MAX_VALUE;
            for (float height : heights) {
                low = Math.min(low, height);
                high = Math.max(high, height);
            }
            // The three small waves add up to at most 0.075 either way.
            assertTrue(high - low > 0.03F, "the surface moves: " + low + " to " + high);
            assertTrue(low > SURFACE - 0.08F && high < SURFACE + 0.08F, low + " to " + high);
        } finally {
            displaced.destroy();
        }
    }

    @Test
    public void testTheWakeRaisesTheSurface() throws Throwable {
        assumeTrue(window != 0, "No OpenGL 4.0 context available");
        ShaderProgram displaced = WaterShaders.displacedSurface();
        try {
            float bumpX = 4.0625F, bumpZ = 4.0625F;
            WakeField wake = new WakeField();
            wake.follow(bumpX, bumpZ, SURFACE);
            wake.addDisplacement(bumpX, bumpZ, 1F, 0F, 0.8F, 0.8F, 0.2F);

            float[] without = heights(displaced, true, null);
            float[] with = heights(displaced, true, wake);
            // Over the bump, the surface is 0.2 higher; away from it, unchanged.
            int top = pixel(bumpX, bumpZ);
            assertEquals(0.2F, with[top] - without[top], 0.02F);
            int beside = pixel(bumpX + 1.5F, bumpZ);
            assertEquals(0F, with[beside] - without[beside], 1e-3F);
            // Halfway out, about (1 - 0.25)^2 of it: the shape is the field's, not a flat-topped step.
            int halfway = pixel(bumpX + 0.4F, bumpZ);
            assertEquals(0.2F * 0.5625F, with[halfway] - without[halfway], 0.03F);
        } finally {
            displaced.destroy();
        }
    }
}
