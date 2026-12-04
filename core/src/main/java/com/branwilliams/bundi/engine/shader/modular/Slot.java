package com.branwilliams.bundi.engine.shader.modular;

/**
 * Named insertion points in a composed shader. Snippets within a slot are emitted by ascending order, then by the
 * order they were added.
 * <br/><br/>
 * The fragment shader's main function is fixed:
 * <pre>
 * Surface surface = defaultSurface();       // every Surface field at its default
 * surface.position = passWorldPos;
 * vec3 viewDir = normalize(viewPosition - passWorldPos);
 * // SURFACE:  fill in the surface from the material
 * vec4 color = vec4(0.0, 0.0, 0.0, surface.baseColor.a);
 * // LIGHTING: accumulate color.rgb from the surface
 * // POST:     adjust color (fog, alpha, ...)
 * // OUTPUT:   write fragColor
 * </pre>
 */
public enum Slot {
    /** Declarations in the vertex shader, before main. */
    VERTEX_DECLARATIONS,
    /**
     * Statements at the end of the vertex shader's main function. {@code localPosition}, {@code worldPosition},
     * {@code passWorldPos}, {@code passViewPos} and {@code gl_Position} are already assigned and may be overridden.
     * */
    VERTEX_MAIN,
    /** Declarations in the tessellation control shader, before main. Only used by tessellated programs. */
    TESS_CONTROL_DECLARATIONS,
    /**
     * Statements that choose the tessellation levels, run once per triangle patch. The vertex shader's outputs are
     * arrays here: {@code passWorldPos[i]} and one array per varying, e.g. {@code passNormal[i]}, for corners
     * i = 0, 1, 2. Snippets set {@code vec3 outerLevels} (initially 1.0): component i is the level of the edge
     * opposite corner i, i.e. between corners i + 1 and i + 2. The inner level is the largest outer level.
     * <br/><br/>
     * Neighboring triangles must give their shared edge the same level, or the mesh cracks, so compute a level from
     * the edge's two endpoints only, symmetrically.
     * */
    TESS_CONTROL,
    /** Declarations in the tessellation evaluation shader, before main. Only used by tessellated programs. */
    TESS_EVALUATION_DECLARATIONS,
    /**
     * Statements run per generated vertex. The varyings are already interpolated from the corners (flat ones take
     * corner 0's value) and may be changed; {@code vec3 tessCoord} holds the barycentric coordinates, and
     * {@code tcs_<varying>[i]} the corner values. Snippets may move {@code vec4 worldPosition}, e.g. to displace the
     * surface; {@code passWorldPos}, {@code passViewPos} and {@code gl_Position} are assigned from it afterwards.
     * */
    TESS_EVALUATION,
    /** Declarations in the fragment shader, after the Surface struct and included libraries. */
    FRAGMENT_DECLARATIONS,
    /**
     * Statements that fill in {@code surface}. The core uses orders 0 (geometric normal), 10 (triplanar setup),
     * 20 (texture samples), 30 (material inputs) and 40 (normal mapping).
     * */
    SURFACE,
    /** Statements that accumulate {@code color.rgb}. The core adds emissive light at order 1000. */
    LIGHTING,
    /** Statements that adjust {@code color} after lighting, e.g. fog. */
    POST,
    /** Statements that write {@code fragColor}. The core writes it at order 1000 based on the output target. */
    OUTPUT
}
