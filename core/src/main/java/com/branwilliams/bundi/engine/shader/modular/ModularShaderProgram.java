package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.material.*;
import com.branwilliams.bundi.engine.shader.*;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.bundi.engine.texture.Texture;
import org.joml.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;

/**
 * A shader program composed by {@link ShaderComposer} for one combination of vertex format, material format,
 * shading model, features and output target. Prefer getting programs from a {@link ShaderVariantCache} rather than
 * constructing them directly.
 * <br/><br/>
 * Binding happens at three frequencies: {@link #bindFrame(FrameContext)} once per frame,
 * {@link #setMaterial(Material)} when the material changes and {@link #setModelMatrix(Transformable)} per object.
 */
public class ModularShaderProgram extends ShaderProgram {

    private static final Logger log = LoggerFactory.getLogger(ModularShaderProgram.class);

    private final Matrix4f modelMatrix = new Matrix4f();

    private final Matrix3f normalMatrix = new Matrix3f();

    private final VertexFormat<?> vertexFormat;

    private final MaterialFormat materialFormat;

    private final ShadingModel shadingModel;

    private final List<ShaderFeature> features;

    private final OutputTarget outputTarget;

    private final ComposedShader composedShader;

    private final boolean hasNormals;

    private final Set<SurfaceInput<?>> warnedMissingConstants = new HashSet<>();

    public ModularShaderProgram(VertexFormat<?> vertexFormat, MaterialFormat materialFormat,
                                ShadingModel shadingModel, List<? extends ShaderFeature> features,
                                OutputTarget outputTarget) throws ShaderInitializationException,
            ShaderUniformException {
        super();
        this.vertexFormat = vertexFormat;
        this.materialFormat = materialFormat;
        this.shadingModel = shadingModel;
        this.features = Collections.unmodifiableList(List.copyOf(features));
        this.outputTarget = outputTarget;
        this.hasNormals = vertexFormat.hasElement(VertexElements.NORMAL);

        this.composedShader = ShaderComposer.compose(vertexFormat, materialFormat, shadingModel, features,
                outputTarget);
        warnAboutShaderDecodedTextures();

        try {
            this.setVertexShader(composedShader.vertexSource());
        } catch (ShaderInitializationException e) {
            throw compileError(e, "vertex", composedShader.vertexSource());
        }
        if (composedShader.isTessellated()) {
            try {
                this.setTessellationControlShader(composedShader.tessControlSource());
            } catch (ShaderInitializationException e) {
                throw compileError(e, "tessellation control", composedShader.tessControlSource());
            }
            try {
                this.setTessellationEvaluationShader(composedShader.tessEvaluationSource());
            } catch (ShaderInitializationException e) {
                throw compileError(e, "tessellation evaluation", composedShader.tessEvaluationSource());
            }
        }
        try {
            this.setFragmentShader(composedShader.fragmentSource());
        } catch (ShaderInitializationException e) {
            throw compileError(e, "fragment", composedShader.fragmentSource());
        }
        this.link();

        this.bind();
        for (String uniform : composedShader.uniforms()) {
            this.createUniform(uniform, false);
        }
        for (Map.Entry<String, Integer> sampler : composedShader.samplerUnits().entrySet()) {
            this.setUniform(sampler.getKey(), sampler.getValue());
        }
        ShaderProgram.unbind();
    }

    /**
     * Linear output targets expect color textures stored as sRGB (decoded by the sampler, in linear space before
     * filtering). Plain textures still work, decoded in the shader after filtering.
     * */
    private void warnAboutShaderDecodedTextures() {
        if (!outputTarget.isLinear()) {
            return;
        }
        for (Map.Entry<SurfaceInput<?>, InputSource> entry : materialFormat.getSources().entrySet()) {
            if (entry.getKey().colorSpace() == ColorSpace.SRGB
                    && entry.getValue() instanceof InputSource.TextureChannel channel
                    && !materialFormat.getSlot(channel.slot()).srgb()) {
                log.warn("Texture slot '{}' holds {} but is not stored as sRGB; it is decoded in the shader instead. "
                        + "Create it with Texture.srgb(...) for correct filtering.", channel.slot(),
                        entry.getKey().name());
            }
        }
    }

    private ShaderInitializationException compileError(ShaderInitializationException cause, String stage,
                                                       String source) {
        String message = String.format("Unable to compile the %s shader for %s, %s, shading model %s, features %s, "
                        + "output %s:%n%s%n%s", stage, vertexFormat, materialFormat, shadingModel.id(),
                features.stream().map(ShaderFeature::key).toList(), outputTarget, cause.getMessage(),
                ComposedShader.withLineNumbers(source));
        log.error(message);
        return new ShaderInitializationException(message);
    }

    /**
     * Binds per-frame values. The program must be bound.
     * */
    public void bindFrame(FrameContext frame) {
        setProjectionMatrix(frame.projection());
        setViewMatrix(frame.camera());
        if (outputTarget == OutputTarget.LDR_TONEMAPPED) {
            setUniform("exposure", frame.exposure());
        }
        for (ShaderFeature feature : features) {
            feature.bindPerFrame(this, frame);
        }
    }

    /**
     * Binds a material's textures and values. The material's format must match this program's.
     * */
    public void setMaterial(Material material) {
        for (TextureSlot slot : materialFormat.getSlots()) {
            Texture texture = material.getTexture(slot.unit());
            if (texture != null) {
                glActiveTexture(GL_TEXTURE0 + slot.unit());
                texture.bind();
            }
        }

        for (Map.Entry<SurfaceInput<?>, InputSource> entry : materialFormat.getSources().entrySet()) {
            if (entry.getValue() instanceof InputSource.Constant) {
                setConstant(entry.getKey(), material);
            }
        }

        if (materialFormat.getMapping() == TextureMapping.TRIPLANAR) {
            setUniform("material_triplanarTile", material.getTriplanarTile());
            setUniform("material_triplanarSharpness", material.getTriplanarSharpness());
        }

        shadingModel.bindPerMaterial(this, material);
        for (ShaderFeature feature : features) {
            feature.bindPerMaterial(this, material);
        }
    }

    private void setConstant(SurfaceInput<?> input, Material material) {
        Object value = material.getConstant(input);
        String uniform = input.uniformName();
        if (value instanceof Float f) {
            setUniform(uniform, f);
        } else if (value instanceof Vector2f v) {
            setUniform(uniform, v);
        } else if (value instanceof Vector3f v) {
            setUniform(uniform, v);
        } else if (value instanceof Vector4f v) {
            setUniform(uniform, v);
        } else if (value == null && warnedMissingConstants.add(input)) {
            log.warn("Material has no constant value for {}; the uniform keeps its previous value. {}",
                    input.name(), material);
        }
    }

    /**
     * Binds an object's transform. Also computes the normal matrix on the CPU.
     * */
    public void setModelMatrix(Transformable transformable) {
        Matrix4f matrix = transformable.toMatrix(modelMatrix);
        this.setUniform("modelMatrix", matrix);
        if (hasNormals) {
            this.setUniform("normalMatrix", matrix.normal(normalMatrix));
        }
        for (ShaderFeature feature : features) {
            feature.bindPerObject(this, transformable);
        }
    }

    public void setProjectionMatrix(Projection projection) {
        this.setUniform("projectionMatrix", projection.toProjectionMatrix());
    }

    public void setViewMatrix(Camera camera) {
        this.setUniform("viewMatrix", camera.toViewMatrix());
        this.setUniform("viewPosition", camera.getPosition());
    }

    public VertexFormat<?> getVertexFormat() {
        return vertexFormat;
    }

    public MaterialFormat getMaterialFormat() {
        return materialFormat;
    }

    public ShadingModel getShadingModel() {
        return shadingModel;
    }

    public List<ShaderFeature> getFeatures() {
        return features;
    }

    public OutputTarget getOutputTarget() {
        return outputTarget;
    }

    /**
     * @return True if the program has tessellation stages, so meshes must be drawn as patches of 3 vertices.
     * */
    public boolean isTessellated() {
        return composedShader.isTessellated();
    }

    /**
     * @return The generated GLSL, for debugging.
     * */
    public ComposedShader getComposedShader() {
        return composedShader;
    }
}
