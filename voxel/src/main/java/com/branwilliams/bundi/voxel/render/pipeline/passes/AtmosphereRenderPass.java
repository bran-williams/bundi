package com.branwilliams.bundi.voxel.render.pipeline.passes;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.shader.FrameBufferObject;
import com.branwilliams.bundi.engine.shader.ShaderInitializationException;
import com.branwilliams.bundi.engine.shader.ShaderUniformException;
import com.branwilliams.bundi.engine.skybox.SkyboxMesh;
import com.branwilliams.bundi.voxel.scene.VoxelPlayGameScene;
import com.branwilliams.bundi.voxel.render.pipeline.VoxelRenderContext;
import com.branwilliams.bundi.voxel.render.pipeline.shaders.AtmosphereShaderProgram;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT;

/**
 * Created by Brandon Williams on 11/28/2018.
 */
public class AtmosphereRenderPass extends RenderPass<VoxelRenderContext> {

    private static final float SUN_POWER = 256F;

    private final Logger log = LoggerFactory.getLogger(getClass());

    private final VoxelPlayGameScene scene;

    private AtmosphereShaderProgram atmosphereShaderProgram;

    private Mesh skyboxMesh;

    public AtmosphereRenderPass(VoxelPlayGameScene scene) {
        this.scene = scene;
    }

    @Override
    public void init(VoxelRenderContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
            this.atmosphereShaderProgram = new AtmosphereShaderProgram(engine.getContext());
        } catch (ShaderUniformException | ShaderInitializationException e) {
            log.error("Unable to create skybox shader program!");
            throw new InitializationException(e);
        }
//        skyboxMesh = new SphereMesh(250, 50, 50, VertexFormat.POSITION, true);
        skyboxMesh = new SkyboxMesh(500);
    }

    @Override
    public void render(VoxelRenderContext renderContext, Engine engine, Window window, double deltaTime) {
        glEnable(GL_DEPTH_TEST);
        glDepthMask(true);

        // draw to screen!!
        FrameBufferObject.unbind();
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);

        // Bind skybox shader program and render skybox.
        this.atmosphereShaderProgram.bind();
        this.atmosphereShaderProgram.setProjectionMatrix(renderContext.getProjection());
        this.atmosphereShaderProgram.setViewMatrix(this.scene.getCamera());
        this.atmosphereShaderProgram.setAtmosphere(this.scene.getAtmosphere(), SUN_POWER);
        MeshRenderer.render(skyboxMesh, null);
    }

    @Override
    public void destroy() {
        super.destroy();
        this.atmosphereShaderProgram.destroy();
        this.skyboxMesh.destroy();
    }
}
