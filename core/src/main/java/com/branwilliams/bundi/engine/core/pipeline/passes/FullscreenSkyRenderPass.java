package com.branwilliams.bundi.engine.core.pipeline.passes;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.mesh.primitive.FullscreenQuadMesh;
import com.branwilliams.bundi.engine.shader.*;
import com.branwilliams.bundi.engine.skybox.Skybox;
import com.branwilliams.bundi.engine.texture.Texture;
import com.branwilliams.bundi.engine.util.IOUtils;
import com.branwilliams.bundi.engine.util.ShaderUtils;
import org.joml.Matrix4f;

import java.util.function.Function;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;

/**
 * Fills the background of a frame buffer with a skybox's cube map, by drawing a full-screen quad on the far plane
 * with a LEQUAL depth test. Pixels covered by geometry fail the test, so only the background is shaded. The depth
 * texture is never sampled, so this works on a frame buffer whose depth attachment is shared with another.
 * <br/><br/>
 * Run it after the scene's geometry, in a frame buffer that still has the scene's depth.
 */
public class FullscreenSkyRenderPass<CurrentContext extends RenderContext> extends RenderPass<CurrentContext> {

    private final Matrix4f inverseViewProjection = new Matrix4f();

    private final Supplier<Camera> camera;

    private final Supplier<Skybox> skybox;

    private final Function<CurrentContext, FrameBufferObject> target;

    private final boolean linearTarget;

    private Supplier<Float> intensity = () -> 1F;

    private ShaderProgram shaderProgram;

    private Mesh quad;

    /**
     * @param target The frame buffer to draw into, or null to draw into whatever is bound.
     * @param linearTarget True if the target holds linear radiance (e.g. an HDR scene buffer). Load the cube map
     *                     as sRGB ({@link com.branwilliams.bundi.engine.texture.TextureLoader#loadCubeMapTexture(
     *                     String, boolean)}) so it is decoded by the sampler; plain cube maps are decoded here.
     * */
    public FullscreenSkyRenderPass(Supplier<Camera> camera, Supplier<Skybox> skybox,
                                   Function<CurrentContext, FrameBufferObject> target, boolean linearTarget) {
        this.camera = camera;
        this.skybox = skybox;
        this.target = target;
        this.linearTarget = linearTarget;
    }

    /**
     * Scales the sky's radiance.
     * */
    public FullscreenSkyRenderPass<CurrentContext> setIntensity(Supplier<Float> intensity) {
        this.intensity = intensity;
        return this;
    }

    @Override
    public void init(CurrentContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
            shaderProgram = new ShaderProgram();
            shaderProgram.setVertexShader(IOUtils.readResource("bundi/shaders/sky/fullscreenSky.vert", null));
            shaderProgram.setFragmentShader(ShaderUtils.addDefines("#version 330 core\n"
                            + IOUtils.readResource("bundi/shaders/sky/fullscreenSky.frag", null),
                    IOUtils.readResource("bundi/shaders/lib/color.glsl", null)));
            shaderProgram.link();
            shaderProgram.createUniform("inverseViewProjectionMatrix");
            shaderProgram.createUniform("cubeMap");
            shaderProgram.createUniform("intensity");
            shaderProgram.createUniform("colorConversion");
            shaderProgram.bind();
            shaderProgram.setUniform("cubeMap", 0);
            ShaderProgram.unbind();
        } catch (ShaderInitializationException | ShaderUniformException e) {
            throw new InitializationException("Unable to create the sky shader program!", e);
        }
        quad = new FullscreenQuadMesh();
    }

    @Override
    public void render(CurrentContext renderContext, Engine engine, Window window, double deltaTime) {
        Skybox skybox = this.skybox.get();
        if (skybox == null || skybox.getMaterial() == null || !skybox.getMaterial().hasTextures()) {
            return;
        }
        Texture cubeMap = skybox.getMaterial().getTexture(0);
        if (cubeMap == null) {
            return;
        }

        if (target != null) {
            target.apply(renderContext).bind();
        }

        // Only shade pixels where no geometry was written, and leave the depth untouched.
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LEQUAL);
        glDepthMask(false);
        glDisable(GL_BLEND);

        shaderProgram.bind();
        Camera camera = this.camera.get();
        inverseViewProjection.set(camera.toViewMatrix()).setTranslation(0F, 0F, 0F);
        renderContext.getProjection().toProjectionMatrix().mul(inverseViewProjection, inverseViewProjection).invert();
        shaderProgram.setUniform("inverseViewProjectionMatrix", inverseViewProjection);
        shaderProgram.setUniform("intensity", intensity.get());
        int colorConversion = linearTarget && !cubeMap.isSrgb() ? 1 : !linearTarget && cubeMap.isSrgb() ? 2 : 0;
        shaderProgram.setUniform("colorConversion", colorConversion);

        glActiveTexture(GL_TEXTURE0);
        cubeMap.bind();
        MeshRenderer.render(quad, null);
        Texture.unbind(cubeMap);
        ShaderProgram.unbind();

        glDepthFunc(GL_LESS);
        glDepthMask(true);
        glEnable(GL_BLEND);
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
