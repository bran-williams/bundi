package com.branwilliams.bundi.engine.material;

import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;

import java.util.regex.Pattern;

/**
 * Where a {@link SurfaceInput} gets its value from.
 */
public sealed interface InputSource {

    Pattern SWIZZLE_PATTERN = Pattern.compile("[rgba]{1,4}");

    /**
     * The value comes from a material uniform, set from {@link Material#getConstant(SurfaceInput)}.
     * */
    record Constant() implements InputSource {}

    /**
     * The value is read from channels of a material texture slot. Several inputs may read from the same slot, which
     * is how packed textures work (e.g. roughness in the alpha channel of a normal map).
     * */
    record TextureChannel(String slot, String swizzle) implements InputSource {
        public TextureChannel {
            if (!SWIZZLE_PATTERN.matcher(swizzle).matches()) {
                throw new IllegalArgumentException("Invalid swizzle: " + swizzle);
            }
        }
    }

    /**
     * The value is read from a vertex attribute, e.g. vertex colors.
     * */
    record VertexAttribute(VertexElement element, String swizzle) implements InputSource {
        public VertexAttribute {
            if (!SWIZZLE_PATTERN.matcher(swizzle).matches()) {
                throw new IllegalArgumentException("Invalid swizzle: " + swizzle);
            }
        }
    }

    /**
     * The value is a fixed GLSL expression compiled into the shader.
     * */
    record Literal(String glsl) implements InputSource {}
}
