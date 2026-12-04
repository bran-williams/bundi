package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.HdrRenderContext;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.ShaderInitializationException;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.ShaderUniformException;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.glEnableVertexAttribArray;
import static org.lwjgl.opengl.GL20.glVertexAttribPointer;
import static org.lwjgl.opengl.GL30.glBindVertexArray;
import static org.lwjgl.opengl.GL30.glDeleteVertexArrays;
import static org.lwjgl.opengl.GL30.glGenVertexArrays;
import static org.lwjgl.opengl.GL32.GL_PROGRAM_POINT_SIZE;

/**
 * Draws the {@link SprayParticles} as soft round points, added to the HDR scene after the water, depth tested but not
 * written, lit by the sky and the sun.
 */
public class SprayRenderPass extends RenderPass<HdrRenderContext> {

    private final WaterView view;

    private final java.util.function.Supplier<SprayParticles> spray;

    private ShaderProgram program;

    private int vao, vbo;

    private final float[] data = new float[SprayParticles.MAX_PARTICLES * 5];

    private FloatBuffer buffer;

    private final Vector3f sunRadiance = new Vector3f();

    private final Vector3f light = new Vector3f();

    public SprayRenderPass(WaterView view, java.util.function.Supplier<SprayParticles> spray) {
        this.view = view;
        this.spray = spray;
    }

    @Override
    public void init(HdrRenderContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
            program = WaterShaders.spray();
        } catch (ShaderInitializationException | ShaderUniformException e) {
            throw new InitializationException("Unable to create the spray shader", e);
        }
        buffer = MemoryUtil.memAllocFloat(data.length);
        vao = glGenVertexArrays();
        vbo = glGenBuffers();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, (long) data.length * Float.BYTES, GL_STREAM_DRAW);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 5 * Float.BYTES, 0);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 2, GL_FLOAT, false, 5 * Float.BYTES, 3L * Float.BYTES);
        glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    @Override
    public void render(HdrRenderContext renderContext, Engine engine, Window window, double deltaTime) {
        SprayParticles particles = spray.get();
        Camera camera = view.getCamera();
        if (particles == null || camera == null || particles.getCount() == 0) {
            return;
        }
        int count = particles.write(data);
        buffer.clear();
        buffer.put(data, 0, count * 5).flip();
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferSubData(GL_ARRAY_BUFFER, 0, buffer);
        glBindBuffer(GL_ARRAY_BUFFER, 0);

        light.set(view.getSkyRadiance()).mul(view.getCameraSkyLight())
                .add(view.getSun().getRadiance(sunRadiance).mul(0.3F));
        program.bind();
        program.setUniform("projectionMatrix", renderContext.getProjection().toProjectionMatrix());
        program.setUniform("viewMatrix", camera.toViewMatrix());
        program.setUniform("pixelsPerUnit", window.getHeight() * 0.5F
                / (float) Math.tan(Math.toRadians(renderContext.getProjection().getFov()) * 0.5));
        program.setUniform("light", light);
        glEnable(GL_PROGRAM_POINT_SIZE);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE);
        glDepthMask(false);
        glBindVertexArray(vao);
        glDrawArrays(GL_POINTS, 0, count);
        glBindVertexArray(0);
        glDepthMask(true);
        glDisable(GL_BLEND);
        glDisable(GL_PROGRAM_POINT_SIZE);
        ShaderProgram.unbind();
    }

    @Override
    public void destroy() {
        super.destroy();
        if (program != null) {
            program.destroy();
        }
        glDeleteBuffers(vbo);
        glDeleteVertexArrays(vao);
        if (buffer != null) {
            MemoryUtil.memFree(buffer);
        }
    }
}
