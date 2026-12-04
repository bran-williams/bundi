package com.branwilliams.bundi.engine.material;

/**
 * How a material's textures are projected onto a surface. The projection parameters (e.g. the triplanar tile size)
 * are material values; only the kind of mapping changes the generated shader.
 */
public enum TextureMapping {
    /** Sample with the mesh's texture coordinates. Requires a UV vertex element. */
    UV,
    /** Sample with three world-space projections blended by the surface normal. Requires no UVs. */
    TRIPLANAR
}
