package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.material.Material;

/**
 * How a surface responds to light. A shading model owns its BRDF; iterating lights, attenuation, fog and output are
 * shared, so a new model is one class plus its GLSL.
 * <br/><br/>
 * A lit model must define these functions (typically by including a library in {@link #contribute}):
 * <pre>
 * vec3 shadeLight(Surface surface, LightSample light, vec3 viewDir);   // light.direction points at the light
 * vec3 shadeAmbient(Surface surface, vec3 viewDir, vec3 ambient);
 * </pre>
 * Models that need surface data beyond {@link com.branwilliams.bundi.engine.material.SurfaceInputs} add fields with
 * {@link ShaderBuildContext#surfaceField} or read custom inputs declared with
 * {@link com.branwilliams.bundi.engine.material.SurfaceInput#custom}.
 * <br/><br/>
 * Built-in models are in {@link ShadingModels}.
 */
public interface ShadingModel {

    /**
     * @return A unique, stable identifier. It is part of the shader cache key.
     * */
    String id();

    /**
     * @return False if the model ignores lights; then lighting features contribute nothing and the surface's base
     * color is output directly.
     * */
    boolean isLit();

    /**
     * Adds the model's GLSL to the shader.
     * */
    void contribute(ShaderBuildContext ctx);

    /**
     * Sets model-specific uniforms for a material.
     * */
    default void bindPerMaterial(ModularShaderProgram program, Material material) {
    }
}
