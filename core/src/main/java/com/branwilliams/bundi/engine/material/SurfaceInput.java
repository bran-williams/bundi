package com.branwilliams.bundi.engine.material;

import com.branwilliams.bundi.engine.shader.GlslType;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A typed input to a surface, such as base color or roughness. Each input becomes a field of the GLSL
 * {@code Surface} struct, with the given default when a material does not provide it.
 * <br/><br/>
 * The standard inputs are in {@link SurfaceInputs}. Custom shading models can declare their own with
 * {@link #custom(String, GlslType, String, ColorSpace)}.
 *
 * @param <T> The Java type of a constant value for this input (Float, Vector2f, Vector3f or Vector4f).
 */
public final class SurfaceInput<T> {

    private static final Pattern NAME_PATTERN = Pattern.compile("[a-zA-Z][a-zA-Z0-9]*");

    private final String name;

    private final GlslType type;

    private final String defaultGlsl;

    private final ColorSpace colorSpace;

    SurfaceInput(String name, GlslType type, String defaultGlsl, ColorSpace colorSpace) {
        if (!NAME_PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException("Surface input names must be alphanumeric identifiers: " + name);
        }
        if (!type.isFloatVector()) {
            throw new IllegalArgumentException("Surface inputs must be float, vec2, vec3 or vec4: " + type);
        }
        this.name = name;
        this.type = type;
        this.defaultGlsl = defaultGlsl;
        this.colorSpace = colorSpace;
    }

    /**
     * Declares a custom surface input, e.g. for a custom {@link com.branwilliams.bundi.engine.shader.modular.ShadingModel}.
     *
     * @param name The GLSL field name within the Surface struct.
     * @param type The GLSL type of the field.
     * @param defaultGlsl The GLSL expression used when a material does not provide this input.
     * @param colorSpace The color space values for this input are authored in.
     * */
    public static <T> SurfaceInput<T> custom(String name, GlslType type, String defaultGlsl, ColorSpace colorSpace) {
        if (SurfaceInputs.byName(name) != null) {
            throw new IllegalArgumentException(name + " is a standard surface input");
        }
        return new SurfaceInput<>(name, type, defaultGlsl, colorSpace);
    }

    public String name() {
        return name;
    }

    public GlslType type() {
        return type;
    }

    public String defaultGlsl() {
        return defaultGlsl;
    }

    public ColorSpace colorSpace() {
        return colorSpace;
    }

    /**
     * @return The name of the material uniform holding a constant value for this input.
     * */
    public String uniformName() {
        return "material_" + name;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SurfaceInput)) return false;
        SurfaceInput<?> that = (SurfaceInput<?>) o;
        return name.equals(that.name) && type == that.type && defaultGlsl.equals(that.defaultGlsl)
                && colorSpace == that.colorSpace;
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, type, defaultGlsl, colorSpace);
    }

    @Override
    public String toString() {
        return "SurfaceInput{" + name + ":" + type.glsl() + "}";
    }
}
