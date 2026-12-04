package com.branwilliams.bundi.engine.shader.modular;

/**
 * What a composed shader writes to {@code fragColor}.
 */
public enum OutputTarget {
    /**
     * The lit color as-is, with no color management: lighting happens in gamma space on the authored sRGB values.
     * This matches how scenes rendered before linear lighting existed. sRGB textures are re-encoded after sampling,
     * so they look the same as plain textures here.
     * */
    DIRECT(false),
    /**
     * Linear HDR radiance, for an HDR scene buffer that is tonemapped later (see
     * {@link com.branwilliams.bundi.engine.core.pipeline.passes.ToneMappingRenderPass}).
     * */
    HDR(true),
    /**
     * Linear lighting, tonemapped and gamma-corrected in the shader. For forward scenes without an HDR buffer.
     * Uses the frame's exposure.
     * */
    LDR_TONEMAPPED(true);

    private final boolean linear;

    OutputTarget(boolean linear) {
        this.linear = linear;
    }

    /**
     * @return True if lighting happens in linear space, so sRGB inputs are decoded.
     * */
    public boolean isLinear() {
        return linear;
    }
}
