package com.branwilliams.bundi.engine.core.pipeline.passes;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.mesh.primitive.FullscreenQuadMesh;
import com.branwilliams.bundi.engine.shader.FrameBufferObject;
import com.branwilliams.bundi.engine.shader.ShaderInitializationException;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.ShaderUniformException;
import com.branwilliams.bundi.engine.texture.Texture;
import com.branwilliams.bundi.engine.util.IOUtils;
import com.branwilliams.bundi.engine.util.ShaderUtils;

import java.util.function.Function;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;

/**
 * Draws a linear HDR texture to the screen: exposure, a tonemapping curve, then sRGB encoding.
 */
public class ToneMappingRenderPass<CurrentContext extends RenderContext> extends RenderPass<CurrentContext> {

    public enum Operator {
        /** 1 - exp(-color * exposure). Soft highlights. */
        EXPONENTIAL,
        /** color / (color + 1). */
        REINHARD,
        /** A fit of the ACES filmic curve. More contrast and saturation. */
        ACES
    }

    private final Function<CurrentContext, Texture> source;

    private final Supplier<Float> exposure;

    private Operator operator = Operator.EXPONENTIAL;

    private ShaderProgram shaderProgram;

    private Mesh quad;

    /**
     * @param source The HDR texture to display, e.g. {@code context -> context.getSceneBuffer().getColor()}.
     * @param exposure Multiplies the radiance before tonemapping.
     * */
    public ToneMappingRenderPass(Function<CurrentContext, Texture> source, Supplier<Float> exposure) {
        this.source = source;
        this.exposure = exposure;
    }

    public ToneMappingRenderPass<CurrentContext> setOperator(Operator operator) {
        this.operator = operator;
        return this;
    }

    public Operator getOperator() {
        return operator;
    }

    @Override
    public void init(CurrentContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
            shaderProgram = new ShaderProgram();
            shaderProgram.setVertexShader(IOUtils.readResource("bundi/shaders/postprocess/fullscreen.vert", null));
            shaderProgram.setFragmentShader(ShaderUtils.addDefines("#version 330 core\n"
                            + IOUtils.readResource("bundi/shaders/postprocess/tonemap.frag", null),
                    IOUtils.readResource("bundi/shaders/lib/color.glsl", null)
                            + IOUtils.readResource("bundi/shaders/lib/tonemap.glsl", null)));
            shaderProgram.link();
            shaderProgram.createUniform("sceneTexture");
            shaderProgram.createUniform("exposure");
            shaderProgram.createUniform("toneMapOperator");
            shaderProgram.bind();
            shaderProgram.setUniform("sceneTexture", 0);
            ShaderProgram.unbind();
        } catch (ShaderInitializationException | ShaderUniformException e) {
            throw new InitializationException("Unable to create the tone mapping shader program!", e);
        }
        quad = new FullscreenQuadMesh();
    }

    @Override
    public void render(CurrentContext renderContext, Engine engine, Window window, double deltaTime) {
        FrameBufferObject.unbind();
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_BLEND);

        shaderProgram.bind();
        shaderProgram.setUniform("exposure", exposure.get());
        shaderProgram.setUniform("toneMapOperator", operator.ordinal());

        Texture texture = source.apply(renderContext);
        glActiveTexture(GL_TEXTURE0);
        texture.bind();
        MeshRenderer.render(quad, null);
        Texture.unbind(texture);
        ShaderProgram.unbind();

        // Restore the usual state for overlays drawn afterwards.
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glEnable(GL_DEPTH_TEST);
    }

    @Override
    public void destroy() {
        super.destroy();
        if (shaderProgram != null) {
            shaderProgram.destroy();
        }
        if (quad != null) {
            quad.destroy();
        }
    }
}
