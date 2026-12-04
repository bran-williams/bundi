package com.branwilliams.cubes.pipeline;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.shader.*;
import com.branwilliams.bundi.engine.shader.dynamic.DynamicShaderProgram;
import com.branwilliams.bundi.engine.shader.dynamic.DynamicVAO;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.cubes.CubesScene;
import com.branwilliams.cubes.math.RaycastResult;
import org.joml.Vector3f;

import java.util.function.Supplier;

import static org.lwjgl.opengl.GL11.GL_LINES;

/**
 * Marks where the player is looking: a line along the surface normal at the exact hit point, and a small cross lying
 * in the surface. Drawn in the HDR scene with depth testing, so terrain in front of it hides it.
 */
public class RaycastResultRenderPass<CurrentContext extends RenderContext> extends RenderPass<CurrentContext> {

    /** Length of the normal line, in world units, up close. */
    private static final float NORMAL_LENGTH = 1.5F;

    /** Half the size of the cross on the surface, up close. */
    private static final float CROSS_SIZE = 0.3F;

    /**
     * Beyond this distance the marker grows with distance, keeping roughly the same size on screen. Lines are one
     * pixel wide in a core profile context, so a fixed-size marker would shrink to nothing.
     * */
    private static final float CONSTANT_SIZE_DISTANCE = 25F;

    /** Lifts the cross off the surface so it does not z-fight with it. */
    private static final float SURFACE_OFFSET = 0.02F;

    /** HDR colors, bright enough to stay saturated after tone mapping. */
    private static final float[] NORMAL_COLOR = {4F, 3F, 0.2F, 1F};

    private static final float[] CROSS_COLOR = {3F, 3F, 3F, 1F};

    private final CubesScene scene;

    private final Supplier<Camera> camera;

    private final Vector3f tangent = new Vector3f();

    private final Vector3f bitangent = new Vector3f();

    private DynamicShaderProgram shaderProgram;

    private DynamicVAO lines;

    public RaycastResultRenderPass(CubesScene scene, Supplier<Camera> camera) {
        this.scene = scene;
        this.camera = camera;
    }

    @Override
    public void init(CurrentContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
            shaderProgram = new DynamicShaderProgram(VertexFormat.POSITION_COLOR, DynamicShaderProgram.VIEW_MATRIX);
        } catch (ShaderInitializationException | ShaderUniformException e) {
            throw new InitializationException("Unable to create the raycast shader program!", e);
        }
        lines = new DynamicVAO(VertexFormat.POSITION_COLOR);
    }

    @Override
    public void render(CurrentContext renderContext, Engine engine, Window window, double deltaTime) {
        RaycastResult raycast = scene.getRaycast();
        if (raycast == null) {
            return;
        }
        Vector3f point = raycast.position;
        Vector3f normal = raycast.normal;

        // Any two directions perpendicular to the normal span the surface's tangent plane.
        Vector3f reference = Math.abs(normal.y) < 0.99F ? new Vector3f(0F, 1F, 0F) : new Vector3f(1F, 0F, 0F);
        normal.cross(reference, tangent).normalize();
        normal.cross(tangent, bitangent).normalize();

        float scale = Math.max(1F, raycast.distance / CONSTANT_SIZE_DISTANCE);
        float normalLength = NORMAL_LENGTH * scale;
        float crossSize = CROSS_SIZE * scale;
        float lift = SURFACE_OFFSET * scale;
        float cx = point.x + normal.x * lift, cy = point.y + normal.y * lift, cz = point.z + normal.z * lift;

        lines.begin();
        // Along the surface normal.
        vertex(cx, cy, cz, NORMAL_COLOR);
        vertex(point.x + normal.x * normalLength, point.y + normal.y * normalLength,
                point.z + normal.z * normalLength, NORMAL_COLOR);
        // A cross in the tangent plane, centered on the hit point.
        vertex(cx - tangent.x * crossSize, cy - tangent.y * crossSize, cz - tangent.z * crossSize, CROSS_COLOR);
        vertex(cx + tangent.x * crossSize, cy + tangent.y * crossSize, cz + tangent.z * crossSize, CROSS_COLOR);
        vertex(cx - bitangent.x * crossSize, cy - bitangent.y * crossSize, cz - bitangent.z * crossSize,
                CROSS_COLOR);
        vertex(cx + bitangent.x * crossSize, cy + bitangent.y * crossSize, cz + bitangent.z * crossSize,
                CROSS_COLOR);

        shaderProgram.bind();
        shaderProgram.setProjectionMatrix(renderContext.getProjection());
        shaderProgram.setViewMatrix(camera.get());
        shaderProgram.setModelMatrix(Transformable.empty());
        lines.draw(GL_LINES);
        ShaderProgram.unbind();
    }

    private void vertex(float x, float y, float z, float[] color) {
        lines.position(x, y, z).color(color[0], color[1], color[2], color[3]).endVertex();
    }

    @Override
    public void destroy() {
        super.destroy();
        if (shaderProgram != null) {
            shaderProgram.destroy();
        }
    }
}
