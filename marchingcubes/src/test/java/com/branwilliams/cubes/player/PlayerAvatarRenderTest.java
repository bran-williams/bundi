package com.branwilliams.cubes.player;

import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.DirectionalLight;
import com.branwilliams.bundi.engine.shader.Environment;
import com.branwilliams.bundi.engine.shader.Fog;
import com.branwilliams.bundi.engine.shader.PointLight;
import com.branwilliams.bundi.engine.shader.Projection;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.modular.FrameContext;
import com.branwilliams.bundi.engine.shader.modular.ModularShaderProgram;
import com.branwilliams.bundi.engine.shader.modular.OutputTarget;
import com.branwilliams.bundi.engine.shader.modular.Renderable;
import com.branwilliams.bundi.engine.shader.modular.ShaderFeature;
import com.branwilliams.bundi.engine.shader.modular.features.FogFeature;
import com.branwilliams.bundi.engine.shader.modular.features.LightingFeature;
import com.branwilliams.cubes.terrain.BakedLightFeature;
import com.branwilliams.cubes.terrain.TerrainMaterialFeature;
import com.branwilliams.cubes.terrain.WetnessFeature;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30.*;

/**
 * Draws the goose with the cubes scene's shader features into an offscreen framebuffer (needs an OpenGL context; skipped
 * without one) and checks what comes out.
 */
public class PlayerAvatarRenderTest {

    private static final int SIZE = 128;

    private static final Environment ENVIRONMENT = new Environment(
            new Fog(0.003F, new Vector4f(0.5F, 0.7F, 0.9F, 1F)),
            new PointLight[] {new PointLight(new Vector3f(3F, 1F, 0F), new Vector3f(1F), 1F)},
            new DirectionalLight[] {new DirectionalLight(new Vector3f(-0.4F, -1F, -0.3F), new Vector3f(1F), 3.5F)},
            null);

    /** As {@link com.branwilliams.cubes.CubesScene} sets up its modular pass. */
    private static final List<ShaderFeature> SCENE_FEATURES = List.of(
            new LightingFeature(() -> ENVIRONMENT).ambient(false),
            new BakedLightFeature(() -> ENVIRONMENT),
            new FogFeature(() -> ENVIRONMENT),
            new TerrainMaterialFeature(() -> null, 4F),
            new WetnessFeature(() -> null, 1F));

    private static long window;

    private static int framebuffer, colorTexture, depthBuffer;

    private static PlayerAvatar avatar;

    @BeforeAll
    public static void createContext() throws Exception {
        ENVIRONMENT.setAmbient(new Vector3f(0.12F, 0.15F, 0.2F));
        if (!glfwInit()) {
            return;
        }
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GL_TRUE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1);
        window = glfwCreateWindow(64, 64, "player avatar test", 0, 0);
        if (window == 0) {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
            window = glfwCreateWindow(64, 64, "player avatar test", 0, 0);
        }
        if (window == 0) {
            return;
        }
        glfwMakeContextCurrent(window);
        GL.createCapabilities();

        framebuffer = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        colorTexture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, colorTexture);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, SIZE, SIZE, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, colorTexture, 0);
        depthBuffer = glGenRenderbuffers();
        glBindRenderbuffer(GL_RENDERBUFFER, depthBuffer);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, SIZE, SIZE);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depthBuffer);
        assertEquals(GL_FRAMEBUFFER_COMPLETE, glCheckFramebufferStatus(GL_FRAMEBUFFER));

        avatar = new PlayerAvatar(AvatarModel.loadResource(GooseRig.MODEL, 1F));
    }

    @AfterAll
    public static void destroyContext() {
        if (window == 0) {
            return;
        }
        avatar.destroy();
        glDeleteFramebuffers(framebuffer);
        glDeleteTextures(colorTexture);
        glDeleteRenderbuffers(depthBuffer);
        glfwDestroyWindow(window);
        glfwTerminate();
    }

    /**
     * Draws the avatar standing at the origin facing {@code yaw}, seen from +X looking at its middle (screen right is
     * -Z), as the scene's modular pass does.
     *
     * @return The image, RGBA, bottom row first.
     * */
    private static ByteBuffer render(float yaw) throws Throwable {
        avatar.setPose(new Vector3f(), yaw);
        List<Renderable> parts = new ArrayList<>();
        avatar.forEach(parts::add);

        Matrix4f perspective = new Matrix4f().perspective((float) Math.toRadians(40), 1F, 0.01F, 100F);
        Projection projection = new Projection(null, 40, 0.01F, 100F) {
            @Override
            public Matrix4f toProjectionMatrix() {
                return perspective;
            }
        };
        Camera camera = new Camera(new Vector3f(3F, 0.5F, 0F));
        camera.lookAt(0F, 0.5F, 0F);

        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glViewport(0, 0, SIZE, SIZE);
        glClearColor(0F, 0F, 0F, 1F);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        glEnable(GL_DEPTH_TEST);
        // The scene draws with back faces culled.
        glEnable(GL_CULL_FACE);

        Renderable first = parts.get(0);
        ModularShaderProgram program = new ModularShaderProgram(first.getMesh().getVertexFormat(),
                first.getMaterial().getMaterialFormat(), first.getMaterial().getShadingModel(), SCENE_FEATURES,
                OutputTarget.HDR);
        try {
            assertFalse(program.isTessellated());
            program.bind();
            program.bindFrame(new FrameContext(projection, camera));
            for (Renderable part : parts) {
                // Every part is the same variant, so they draw with one program as the pass would group them.
                assertEquals(first.getMesh().getVertexFormat(), part.getMesh().getVertexFormat());
                assertEquals(first.getMaterial().getMaterialFormat(), part.getMaterial().getMaterialFormat());
                program.setMaterial(part.getMaterial());
                program.setModelMatrix(part.getTransform());
                MeshRenderer.render(part.getMesh(), null);
            }
            ShaderProgram.unbind();
        } finally {
            program.destroy();
        }
        ByteBuffer pixels = BufferUtils.createByteBuffer(SIZE * SIZE * 4);
        glReadPixels(0, 0, SIZE, SIZE, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        assertEquals(GL_NO_ERROR, glGetError());
        return pixels;
    }

    private static int channel(ByteBuffer pixels, int x, int y, int c) {
        return pixels.get((y * SIZE + x) * 4 + c) & 0xFF;
    }

    /** The beak and feet: orange and brown. */
    private static boolean isWarm(ByteBuffer pixels, int x, int y) {
        int r = channel(pixels, x, y, 0), g = channel(pixels, x, y, 1), b = channel(pixels, x, y, 2);
        return r > 25 && g < r * 0.7F && b < r * 0.4F;
    }

    /** The body: white, lit to some grey. */
    private static boolean isWhite(ByteBuffer pixels, int x, int y) {
        int r = channel(pixels, x, y, 0), g = channel(pixels, x, y, 1), b = channel(pixels, x, y, 2);
        return r > 60 && Math.abs(r - g) < 25 && Math.abs(r - b) < 40;
    }

    @Test
    public void testDrawsTheGooseInItsColors() throws Throwable {
        assumeTrue(window != 0, "No OpenGL context available");
        ByteBuffer pixels = render(0F);
        int covered = 0, warm = 0, white = 0;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (channel(pixels, x, y, 0) + channel(pixels, x, y, 1) + channel(pixels, x, y, 2) > 0) {
                    covered++;
                }
                warm += isWarm(pixels, x, y) ? 1 : 0;
                white += isWhite(pixels, x, y) ? 1 : 0;
            }
        }
        float coverage = covered / (float) (SIZE * SIZE);
        assertTrue(coverage > 0.05F && coverage < 0.6F, "coverage " + coverage);
        assertTrue(white > covered / 3, "white " + white + " of " + covered);
        assertTrue(warm > 20, "warm " + warm);
    }

    @Test
    public void testFacesTheWayItsYawSays() throws Throwable {
        assumeTrue(window != 0, "No OpenGL context available");
        // From +X, screen right is -Z. Facing +Z (yaw 0) the beak is on the left; facing -Z (yaw 180), the right.
        assertTrue(beakX(render(0F)) < SIZE / 2F - 8, "facing +Z");
        assertTrue(beakX(render(180F)) > SIZE / 2F + 8, "facing -Z");
    }

    /**
     * @return The mean x of the warm pixels in the top half of the image: the beak (the feet are at the bottom).
     * */
    private static float beakX(ByteBuffer pixels) {
        float sum = 0F;
        int count = 0;
        for (int y = SIZE / 2; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (isWarm(pixels, x, y)) {
                    sum += x;
                    count++;
                }
            }
        }
        assertTrue(count > 0, "no beak in view");
        return sum / count;
    }
}
