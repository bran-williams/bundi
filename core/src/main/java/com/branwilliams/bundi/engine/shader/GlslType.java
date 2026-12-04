package com.branwilliams.bundi.engine.shader;

/**
 * GLSL types used when composing shaders and binding uniforms.
 */
public enum GlslType {
    FLOAT("float", 1),
    VEC2("vec2", 2),
    VEC3("vec3", 3),
    VEC4("vec4", 4),
    INT("int", 1),
    MAT3("mat3", 9),
    MAT4("mat4", 16),
    SAMPLER_2D("sampler2D", 0),
    SAMPLER_CUBE("samplerCube", 0),
    SAMPLER_2D_ARRAY("sampler2DArray", 0),
    SAMPLER_3D("sampler3D", 0);

    private final String glsl;

    private final int components;

    GlslType(String glsl, int components) {
        this.glsl = glsl;
        this.components = components;
    }

    /**
     * @return The GLSL keyword for this type.
     * */
    public String glsl() {
        return glsl;
    }

    /**
     * @return The number of float components of this type, 0 for samplers.
     * */
    public int components() {
        return components;
    }

    public boolean isSampler() {
        return this == SAMPLER_2D || this == SAMPLER_CUBE || this == SAMPLER_2D_ARRAY || this == SAMPLER_3D;
    }

    /**
     * @return True for float, vec2, vec3 and vec4.
     * */
    public boolean isFloatVector() {
        return this == FLOAT || this == VEC2 || this == VEC3 || this == VEC4;
    }

    /**
     * @return The float vector type with the given number of components (1 to 4).
     * */
    public static GlslType floatVector(int components) {
        switch (components) {
            case 1: return FLOAT;
            case 2: return VEC2;
            case 3: return VEC3;
            case 4: return VEC4;
            default: throw new IllegalArgumentException("No float vector type with " + components + " components");
        }
    }

    /**
     * The default swizzle used to read a value of this type from a vec4, e.g. "rgb" for vec3.
     * */
    public String defaultSwizzle() {
        switch (this) {
            case FLOAT: return "r";
            case VEC2: return "rg";
            case VEC3: return "rgb";
            case VEC4: return "rgba";
            default: throw new IllegalStateException(this + " cannot be read from a texture channel");
        }
    }
}
