package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.shader.Transformable;

/**
 * An optional piece of shader functionality, such as lighting, fog or billboarding. Features contribute GLSL through
 * a {@link ShaderBuildContext} and bind their uniforms at one of three frequencies.
 */
public interface ShaderFeature {

    /**
     * @return A string identifying this feature and every setting that changes its generated GLSL. It is part of the
     * shader cache key, so two features with the same key must generate the same code.
     * */
    String key();

    /**
     * Adds this feature's GLSL to the shader.
     * */
    void contribute(ShaderBuildContext ctx);

    /**
     * Called once per frame, after the program is bound.
     * */
    default void bindPerFrame(ModularShaderProgram program, FrameContext frame) {
    }

    /**
     * Called when the material being rendered changes.
     * */
    default void bindPerMaterial(ModularShaderProgram program, Material material) {
    }

    /**
     * Called for each rendered object.
     * */
    default void bindPerObject(ModularShaderProgram program, Transformable transformable) {
    }
}
