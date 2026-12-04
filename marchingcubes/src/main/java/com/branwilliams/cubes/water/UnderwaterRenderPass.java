package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.HdrRenderContext;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.mesh.primitive.FullscreenQuadMesh;
import com.branwilliams.bundi.engine.shader.HdrSceneBuffer;
import com.branwilliams.bundi.engine.shader.Projection;
import com.branwilliams.bundi.engine.shader.ShaderInitializationException;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.ShaderUniformException;
import com.branwilliams.bundi.engine.texture.Texture;
import org.joml.Vector3f;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;

/**
 * While the camera is under water, absorbs and tints the whole view by the water between each pixel and the camera,
 * with a slight wobble. Runs after the water surface, on a copy of the finished HDR scene.
 */
public class UnderwaterRenderPass extends RenderPass<HdrRenderContext> {

    private final WaterView view;

    private final Vector3f scatter = new Vector3f();

    private ShaderProgram program;

    private Mesh quad;

    private SceneCopyBuffer sceneCopy;

    public UnderwaterRenderPass(WaterView view) {
        this.view = view;
    }

    @Override
    public void init(HdrRenderContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
            program = WaterShaders.underwater();
        } catch (ShaderInitializationException | ShaderUniformException e) {
            throw new InitializationException("Unable to create the underwater shader", e);
        }
        quad = new FullscreenQuadMesh();
    }

    private final org.joml.Matrix4f inverseProjection = new org.joml.Matrix4f();

    private final org.joml.Matrix4f inverseView = new org.joml.Matrix4f();

    @Override
    public void render(HdrRenderContext renderContext, Engine engine, Window window, double deltaTime) {
        if (!view.isUnderwater()) {
            return;
        }
        HdrSceneBuffer scene = renderContext.getSceneBuffer();
        sceneCopy = WaterRenderPass.ensureCopy(sceneCopy, scene);
        sceneCopy.copyFrom(scene, true);

        Projection projection = renderContext.getProjection();
        float light = view.getCameraSkyLight();
        // The water's color in the light where the camera is.
        scatter.set(WaterShaders.SCATTER_COLOR).mul(view.getSkyRadiance()).mul(light);

        program.bind();
        program.setUniform("sceneColor", 0);
        program.setUniform("sceneDepth", 1);
        program.setUniform("nearPlane", projection.getNear());
        program.setUniform("farPlane", projection.getFar());
        program.setUniform("time", view.getTime());
        program.setUniform("absorption", WaterShaders.ABSORPTION);
        program.setUniform("scatter", scatter);
        program.setUniform("inverseProjection", projection.toProjectionMatrix().invert(inverseProjection));
        program.setUniform("inverseView", view.getCamera().toViewMatrix().invert(inverseView));
        program.setUniform("surfaceHeight", view.getSurfaceHeight());
        glActiveTexture(GL_TEXTURE0);
        sceneCopy.getColor().bind();
        glActiveTexture(GL_TEXTURE0 + 1);
        sceneCopy.getDepth().bind();

        glDisable(GL_DEPTH_TEST);
        MeshRenderer.render(quad, null);
        glEnable(GL_DEPTH_TEST);

        Texture.unbind();
        glActiveTexture(GL_TEXTURE0);
        Texture.unbind();
        ShaderProgram.unbind();
    }

    @Override
    public void destroy() {
        super.destroy();
        if (program != null) {
            program.destroy();
        }
        if (quad != null) {
            quad.destroy();
        }
        if (sceneCopy != null) {
            sceneCopy.destroy();
        }
    }
}
