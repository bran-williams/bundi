package com.branwilliams.bundi.engine.shader.modular;

/**
 * The shader stages a composed program has. The tessellation stages exist only in programs that call
 * {@link ShaderBuildContext#enableTessellation()}.
 */
public enum ShaderStage {
    VERTEX,
    TESS_CONTROL,
    TESS_EVALUATION,
    FRAGMENT
}
