package com.branwilliams.bundi.engine.material;

import com.branwilliams.bundi.engine.shader.GlslType;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The standard surface inputs. Every generated {@code Surface} struct has a field for each of these, so shading
 * models can read any of them; a material only needs to supply the ones it cares about.
 */
public final class SurfaceInputs {

    private SurfaceInputs() {}

    /** Albedo/diffuse color (rgb) and opacity (a). */
    public static final SurfaceInput<Vector4f> BASE_COLOR =
            new SurfaceInput<>("baseColor", GlslType.VEC4, "vec4(1.0)", ColorSpace.SRGB);

    /**
     * A tangent-space normal map sample, encoded in the 0 to 1 range. This input is special: instead of being copied
     * into the Surface it perturbs {@code surface.normal}.
     * */
    public static final SurfaceInput<Vector3f> NORMAL =
            new SurfaceInput<>("normalMap", GlslType.VEC3, "vec3(0.5, 0.5, 1.0)", ColorSpace.LINEAR);

    /** Light emitted by the surface. */
    public static final SurfaceInput<Vector3f> EMISSIVE =
            new SurfaceInput<>("emissive", GlslType.VEC3, "vec3(0.0)", ColorSpace.SRGB);

    /** PBR: 0 for dielectrics, 1 for metals. */
    public static final SurfaceInput<Float> METALLIC =
            new SurfaceInput<>("metallic", GlslType.FLOAT, "0.0", ColorSpace.LINEAR);

    /** PBR: perceptual roughness, 0 is mirror-like. */
    public static final SurfaceInput<Float> ROUGHNESS =
            new SurfaceInput<>("roughness", GlslType.FLOAT, "0.5", ColorSpace.LINEAR);

    /** Ambient occlusion, 1 is unoccluded. */
    public static final SurfaceInput<Float> AO =
            new SurfaceInput<>("ao", GlslType.FLOAT, "1.0", ColorSpace.LINEAR);

    /** Blinn-Phong: specular color/intensity. */
    public static final SurfaceInput<Vector3f> SPECULAR =
            new SurfaceInput<>("specular", GlslType.VEC3, "vec3(0.0)", ColorSpace.LINEAR);

    /** Blinn-Phong: specular exponent. */
    public static final SurfaceInput<Float> SHININESS =
            new SurfaceInput<>("shininess", GlslType.FLOAT, "64.0", ColorSpace.LINEAR);

    private static final List<SurfaceInput<?>> ALL = Collections.unmodifiableList(Arrays.asList(
            BASE_COLOR, NORMAL, EMISSIVE, METALLIC, ROUGHNESS, AO, SPECULAR, SHININESS));

    /**
     * @return Every standard surface input.
     * */
    public static List<SurfaceInput<?>> all() {
        return ALL;
    }

    /**
     * @return True if the input is one of the standard inputs.
     * */
    public static boolean isStandard(SurfaceInput<?> input) {
        return ALL.contains(input);
    }

    /**
     * @return The standard input with the given name, or null.
     * */
    public static SurfaceInput<?> byName(String name) {
        // ALL may still be null while the constants above are being initialized.
        if (ALL == null) {
            return null;
        }
        for (SurfaceInput<?> input : ALL) {
            if (input.name().equals(name)) {
                return input;
            }
        }
        return null;
    }
}
