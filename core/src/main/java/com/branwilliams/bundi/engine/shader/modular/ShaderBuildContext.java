package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.material.MaterialFormat;
import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;

/**
 * What {@link ShadingModel}s and {@link ShaderFeature}s use to contribute to a composed shader. Everything is
 * declared structurally, so the composer can order code, deduplicate libraries, create uniforms and report missing
 * dependencies before anything reaches the GLSL compiler.
 * <br/><br/>
 * Symbols available to snippets: {@code localPosition}, {@code worldPosition}, {@code passWorldPos},
 * {@code passViewPos} (vertex and fragment); {@code surface}, {@code viewDir}, {@code geometricNormal},
 * {@code color} (fragment main); one varying per vertex element, named by
 * {@link com.branwilliams.bundi.engine.shader.dynamic.VertexElement#getPassName()} (e.g. {@code passNormal}); and
 * {@code triplanar} when the material uses triplanar mapping.
 */
public interface ShaderBuildContext {

    /** The library directory for {@link #include(String)}. */
    String LIBRARY = "bundi/shaders/lib/";

    VertexFormat<?> vertexFormat();

    MaterialFormat materialFormat();

    ShadingModel shadingModel();

    OutputTarget outputTarget();

    /**
     * Adds {@code #define name} to both stages.
     * */
    void define(String name);

    /**
     * Adds {@code #define name value} to both stages.
     * */
    void define(String name, String value);

    /**
     * Includes a GLSL resource in the fragment shader. Each resource is included once, in first-include order.
     * */
    default void include(String resource) {
        include(ShaderStage.FRAGMENT, resource);
    }

    /**
     * Includes a GLSL resource in a stage. Each resource is included once per stage, in first-include order.
     * Lines of the form {@code #include "path"} inside included resources are resolved the same way.
     * */
    void include(ShaderStage stage, String resource);

    /**
     * Declares a uniform in a stage and creates it on the program. Declaring the same uniform twice is allowed if
     * the types match.
     * */
    void uniform(ShaderStage stage, GlslType type, String name);

    /**
     * Creates a uniform that is declared by included GLSL, e.g. a member of a struct array:
     * {@code "pointLights[0].position"}.
     * */
    void registerUniform(String name);

    /**
     * Sets a sampler uniform to a texture unit when the program is created.
     * */
    void samplerUnit(String samplerUniform, int unit);

    /**
     * Declares a value passed from the vertex to the fragment shader, assigned from the given vertex expression.
     * */
    void varying(GlslType type, String name, String vertexExpression);

    /**
     * Like {@link #varying}, but not interpolated across the primitive (GLSL {@code flat}): every fragment gets the
     * provoking vertex's value.
     * */
    void flatVarying(GlslType type, String name, String vertexExpression);

    /**
     * Adds tessellation control and evaluation stages, which subdivide every triangle (see {@link Slot#TESS_CONTROL}
     * and {@link Slot#TESS_EVALUATION}). The program is compiled as GLSL 4.00 and draws its meshes as patches, so it
     * needs an OpenGL 4.0 context and triangle meshes.
     * */
    void enableTessellation();

    /**
     * @return True once a contribution has enabled tessellation.
     * */
    boolean isTessellated();

    /**
     * Adds a field to the Surface struct, for shading models that need more than the standard inputs.
     * */
    void surfaceField(GlslType type, String name, String defaultGlsl);

    /**
     * Adds GLSL to a slot.
     *
     * @param order Snippets in a slot are emitted by ascending order. See {@link Slot} for the orders the core uses.
     * */
    void snippet(Slot slot, int order, String glsl);

    /**
     * Declares that this contribution makes a symbol available to others.
     * */
    void provides(String symbol);

    /**
     * Declares that this contribution needs a symbol. Composition fails with the reason if nothing provides it.
     * */
    void requires(String symbol, String reason);

    /**
     * @return The expression converted from sRGB to linear when the output target lights in linear space, otherwise
     * unchanged.
     * */
    default String toLinear(String srgbExpression) {
        return outputTarget().isLinear() ? "srgbToLinear(" + srgbExpression + ")" : srgbExpression;
    }
}
