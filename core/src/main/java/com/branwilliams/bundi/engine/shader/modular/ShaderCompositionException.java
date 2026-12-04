package com.branwilliams.bundi.engine.shader.modular;

/**
 * Thrown when a combination of vertex format, material format, shading model and features cannot be composed into a
 * shader, e.g. a missing dependency. These are configuration errors, reported before GLSL compilation.
 */
public class ShaderCompositionException extends RuntimeException {

    public ShaderCompositionException(String message) {
        super(message);
    }
}
