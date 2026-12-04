package com.branwilliams.bundi.engine.material;

/**
 * The color space a material input is authored in. Shaders that light in linear space decode {@link #SRGB} inputs
 * before using them.
 */
public enum ColorSpace {
    /** Color data authored for display, e.g. albedo textures and hex colors. */
    SRGB,
    /** Data that is not a color, e.g. normals, roughness and metallic values. */
    LINEAR
}
