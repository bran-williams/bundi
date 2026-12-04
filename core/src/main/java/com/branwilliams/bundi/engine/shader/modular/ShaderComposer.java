package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.material.*;
import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.bundi.engine.util.IOUtils;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Composes GLSL programs from a vertex format, a material format, a shading model and a list of features.
 * <br/><br/>
 * The vertex and fragment shaders have fixed skeletons (see {@link Slot}). The composer fills them from structured
 * contributions: defines, library includes, uniforms, varyings, Surface fields and ordered snippets. Contributions
 * declare the symbols they provide and require, and composition fails with a readable message when a requirement is
 * not met.
 */
public final class ShaderComposer {

    private static final Pattern INCLUDE_PATTERN = Pattern.compile("^\\s*#include\\s+\"([^\"]+)\"\\s*$",
            Pattern.MULTILINE);

    private static final String VERSION = "#version 330 core";

    /** Tessellated programs use GLSL 4.00 in every stage, for the tessellation stages and {@code precise}. */
    private static final String TESSELLATION_VERSION = "#version 400 core";

    private ShaderComposer() {}

    public static ComposedShader compose(VertexFormat<?> vertexFormat, MaterialFormat materialFormat,
                                         ShadingModel shadingModel, List<? extends ShaderFeature> features,
                                         OutputTarget outputTarget) {
        Composition composition = new Composition(vertexFormat, materialFormat, shadingModel, outputTarget);
        composition.contributeCore();
        shadingModel.contribute(composition);
        for (ShaderFeature feature : features) {
            feature.contribute(composition);
        }
        composition.finish();
        return composition.render();
    }

    private record Snippet(int order, int sequence, String glsl) {}

    private record Varying(String type, String name, String vertexExpression, boolean flat) {

        String qualifier() {
            return flat ? "flat " : "";
        }
    }

    private record SurfaceField(String type, String name, String defaultGlsl) {}

    private record Requirement(String symbol, String reason) {}

    private static final class Composition implements ShaderBuildContext {

        private final VertexFormat<?> vertexFormat;

        private final MaterialFormat materialFormat;

        private final ShadingModel shadingModel;

        private final OutputTarget outputTarget;

        private final Map<String, String> defines = new LinkedHashMap<>();

        private final Map<ShaderStage, LinkedHashSet<String>> includes = new EnumMap<>(ShaderStage.class);

        private final Map<ShaderStage, Map<String, GlslType>> uniformDeclarations = new EnumMap<>(ShaderStage.class);

        private final Set<String> uniforms = new LinkedHashSet<>();

        private final Map<String, Integer> samplerUnits = new LinkedHashMap<>();

        private final List<Varying> varyings = new ArrayList<>();

        private final List<SurfaceField> surfaceFields = new ArrayList<>();

        private final Map<Slot, List<Snippet>> snippets = new EnumMap<>(Slot.class);

        private final Set<String> provided = new HashSet<>();

        private final List<Requirement> requirements = new ArrayList<>();

        private int sequence;

        private boolean tessellated;

        private Composition(VertexFormat<?> vertexFormat, MaterialFormat materialFormat, ShadingModel shadingModel,
                            OutputTarget outputTarget) {
            this.vertexFormat = Objects.requireNonNull(vertexFormat);
            this.materialFormat = Objects.requireNonNull(materialFormat);
            this.shadingModel = Objects.requireNonNull(shadingModel);
            this.outputTarget = Objects.requireNonNull(outputTarget);
            for (ShaderStage stage : ShaderStage.values()) {
                includes.put(stage, new LinkedHashSet<>());
                uniformDeclarations.put(stage, new LinkedHashMap<>());
            }
            for (Slot slot : Slot.values()) {
                snippets.put(slot, new ArrayList<>());
            }
        }

        @Override
        public VertexFormat<?> vertexFormat() {
            return vertexFormat;
        }

        @Override
        public MaterialFormat materialFormat() {
            return materialFormat;
        }

        @Override
        public ShadingModel shadingModel() {
            return shadingModel;
        }

        @Override
        public OutputTarget outputTarget() {
            return outputTarget;
        }

        @Override
        public void define(String name) {
            define(name, "");
        }

        @Override
        public void define(String name, String value) {
            String existing = defines.get(name);
            if (existing != null && !existing.equals(value)) {
                throw new ShaderCompositionException(String.format("#define %s is defined as both '%s' and '%s'",
                        name, existing, value));
            }
            defines.put(name, value);
        }

        @Override
        public void include(ShaderStage stage, String resource) {
            includes.get(stage).add(resource);
        }

        @Override
        public void uniform(ShaderStage stage, GlslType type, String name) {
            Map<String, GlslType> declarations = uniformDeclarations.get(stage);
            GlslType existing = declarations.get(name);
            if (existing != null && existing != type) {
                throw new ShaderCompositionException(String.format("Uniform %s is declared as both %s and %s",
                        name, existing.glsl(), type.glsl()));
            }
            declarations.put(name, type);
            uniforms.add(name);
            provided.add(name);
        }

        @Override
        public void registerUniform(String name) {
            uniforms.add(name);
        }

        @Override
        public void samplerUnit(String samplerUniform, int unit) {
            samplerUnits.put(samplerUniform, unit);
        }

        @Override
        public void varying(GlslType type, String name, String vertexExpression) {
            varying(type.glsl(), name, vertexExpression, false);
        }

        @Override
        public void flatVarying(GlslType type, String name, String vertexExpression) {
            varying(type.glsl(), name, vertexExpression, true);
        }

        private void varying(String type, String name, String vertexExpression, boolean flat) {
            for (Varying varying : varyings) {
                if (varying.name().equals(name)) {
                    throw new ShaderCompositionException("Varying " + name + " is declared twice");
                }
            }
            varyings.add(new Varying(type, name, vertexExpression, flat));
            provided.add(name);
        }

        @Override
        public void enableTessellation() {
            tessellated = true;
        }

        @Override
        public boolean isTessellated() {
            return tessellated;
        }

        @Override
        public void surfaceField(GlslType type, String name, String defaultGlsl) {
            for (SurfaceInput<?> input : SurfaceInputs.all()) {
                if (input.name().equals(name)) {
                    throw new ShaderCompositionException(name + " is already a standard Surface field");
                }
            }
            for (SurfaceField field : surfaceFields) {
                if (field.name().equals(name)) {
                    if (!field.type().equals(type.glsl())) {
                        throw new ShaderCompositionException("Surface field " + name + " is declared twice");
                    }
                    return;
                }
            }
            surfaceFields.add(new SurfaceField(type.glsl(), name, defaultGlsl));
        }

        @Override
        public void snippet(Slot slot, int order, String glsl) {
            snippets.get(slot).add(new Snippet(order, sequence++, glsl));
        }

        @Override
        public void provides(String symbol) {
            provided.add(symbol);
        }

        @Override
        public void requires(String symbol, String reason) {
            requirements.add(new Requirement(symbol, reason));
        }

        /**
         * Positions, vertex element varyings, the geometric normal, the material and emissive light.
         * */
        private void contributeCore() {
            if (!vertexFormat.hasPositionElement()) {
                throw new ShaderCompositionException("The vertex format must have a position element: "
                        + vertexFormat);
            }
            for (String symbol : Arrays.asList("localPosition", "worldPosition", "passWorldPos", "passViewPos",
                    "viewPosition", "viewDir", "surface", "color", "geometricNormal")) {
                provides(symbol);
            }
            include(ShaderStage.FRAGMENT, LIBRARY + "color.glsl");

            for (VertexElement element : vertexFormat) {
                contributeVertexElement(element);
            }

            String geometricNormal = vertexFormat.hasElement(VertexElements.NORMAL)
                    ? "normalize(" + VertexElements.NORMAL.getPassName() + ")"
                    // Flat normals from screen-space derivatives when the mesh has none.
                    : "normalize(cross(dFdx(passWorldPos), dFdy(passWorldPos)))";
            snippet(Slot.SURFACE, 0, "vec3 geometricNormal = " + geometricNormal + ";\n"
                    + "surface.normal = geometricNormal;");

            contributeMaterial();

            snippet(Slot.LIGHTING, 1000, "color.rgb += surface.emissive;");
        }

        private void contributeVertexElement(VertexElement element) {
            if (element == VertexElements.POSITION || element == VertexElements.POSITION_2D
                    || element == VertexElements.BITANGENT) {
                return;
            }
            String expression = element.getVariableName();
            if (element == VertexElements.NORMAL) {
                uniform(ShaderStage.VERTEX, GlslType.MAT3, "normalMatrix");
                expression = "normalMatrix * " + element.getVariableName();
            } else if (element == VertexElements.TANGENT) {
                expression = "mat3(modelMatrix) * " + element.getVariableName();
            }
            varying(element.getType(), element.getPassName(), expression, element.isFlat());
        }

        private void contributeMaterial() {
            boolean triplanar = materialFormat.getMapping() == TextureMapping.TRIPLANAR
                    && materialFormat.hasTextures();

            for (TextureSlot slot : materialFormat.getSlots()) {
                uniform(ShaderStage.FRAGMENT, GlslType.SAMPLER_2D, slot.uniformName());
                samplerUnit(slot.uniformName(), slot.unit());
            }

            if (triplanar) {
                include(ShaderStage.FRAGMENT, LIBRARY + "triplanar.glsl");
                uniform(ShaderStage.FRAGMENT, GlslType.FLOAT, "material_triplanarTile");
                uniform(ShaderStage.FRAGMENT, GlslType.FLOAT, "material_triplanarSharpness");
                snippet(Slot.SURFACE, 10, "TriplanarCoords triplanar = computeTriplanar(passWorldPos, "
                        + "geometricNormal, material_triplanarTile, material_triplanarSharpness);");
                provides("triplanar");
            }

            // Sample each texture slot once, so packed slots are not sampled per channel.
            Set<String> sampledSlots = new LinkedHashSet<>();
            for (Map.Entry<SurfaceInput<?>, InputSource> entry : materialFormat.getSources().entrySet()) {
                if (entry.getValue() instanceof InputSource.TextureChannel channel) {
                    // Triplanar normal maps sample their slot themselves.
                    if (!(triplanar && entry.getKey().equals(SurfaceInputs.NORMAL))) {
                        sampledSlots.add(channel.slot());
                    }
                }
            }
            String uv = VertexElements.UV.getPassName();
            if (!triplanar && !sampledSlots.isEmpty()) {
                requires(uv, "UV-mapped material textures need texture coordinates; use triplanar mapping for "
                        + "meshes without UVs");
            }
            for (String slot : sampledSlots) {
                String sampler = materialFormat.getSlot(slot).uniformName();
                String sample = triplanar ? "sampleTriplanar(" + sampler + ", triplanar)"
                        : "texture(" + sampler + ", " + uv + ")";
                snippet(Slot.SURFACE, 20, "vec4 tex_" + slot + " = " + sample + ";");
            }

            for (Map.Entry<SurfaceInput<?>, InputSource> entry : materialFormat.getSources().entrySet()) {
                SurfaceInput<?> input = entry.getKey();
                InputSource source = entry.getValue();
                if (input.equals(SurfaceInputs.NORMAL)) {
                    contributeNormalMap(source, triplanar);
                    continue;
                }
                if (!SurfaceInputs.isStandard(input)) {
                    surfaceField(input.type(), input.name(), input.defaultGlsl());
                }
                if (source instanceof InputSource.Constant) {
                    uniform(ShaderStage.FRAGMENT, input.type(), input.uniformName());
                }
                if (source instanceof InputSource.VertexAttribute attribute) {
                    requires(attribute.element().getPassName(), input.name() + " is read from the vertex attribute "
                            + attribute.element().getVariableName());
                }
                snippet(Slot.SURFACE, 30, "surface." + input.name() + " = " + inputExpression(input, source) + ";");
            }
        }

        private void contributeNormalMap(InputSource source, boolean triplanar) {
            if (!(source instanceof InputSource.TextureChannel channel)) {
                throw new ShaderCompositionException("A normal map must come from a texture: " + source);
            }
            String sampler = materialFormat.getSlot(channel.slot()).uniformName();
            if (triplanar) {
                snippet(Slot.SURFACE, 40,
                        "surface.normal = sampleTriplanarNormal(" + sampler + ", triplanar, geometricNormal);");
                return;
            }

            include(ShaderStage.FRAGMENT, LIBRARY + "normal_mapping.glsl");
            String tangentNormal = "vec3 tangentNormal = tex_" + channel.slot() + "." + channel.swizzle()
                    + " * 2.0 - 1.0;\n";
            if (vertexFormat.hasElement(VertexElements.TANGENT)) {
                snippet(Slot.SURFACE, 40, tangentNormal + "surface.normal = applyNormalMap(geometricNormal, "
                        + VertexElements.TANGENT.getPassName() + ", tangentNormal);");
            } else {
                snippet(Slot.SURFACE, 40, tangentNormal + "surface.normal = applyNormalMapDerivatives("
                        + "geometricNormal, passWorldPos, " + VertexElements.UV.getPassName() + ", tangentNormal);");
            }
        }

        private String inputExpression(SurfaceInput<?> input, InputSource source) {
            String expression;
            int components;
            if (source instanceof InputSource.Constant) {
                expression = input.uniformName();
                components = input.type().components();
            } else if (source instanceof InputSource.TextureChannel channel) {
                expression = "tex_" + channel.slot() + "." + channel.swizzle();
                components = channel.swizzle().length();
            } else if (source instanceof InputSource.VertexAttribute attribute) {
                expression = attribute.element().getPassName() + "." + attribute.swizzle();
                components = attribute.swizzle().length();
            } else if (source instanceof InputSource.Literal literal) {
                // Literals are written in the shader's working space and used as-is.
                return literal.glsl();
            } else {
                throw new ShaderCompositionException("Unknown input source " + source);
            }

            if (input.type() == GlslType.VEC4 && components == 3) {
                expression = "vec4(" + expression + ", 1.0)";
            }

            // sRGB textures are decoded to linear by the sampler (color channels only, never alpha).
            boolean decodedBySampler = source instanceof InputSource.TextureChannel channel
                    && materialFormat.getSlot(channel.slot()).srgb()
                    && channel.swizzle().matches(".*[rgb].*");
            boolean isColor = input.colorSpace() == ColorSpace.SRGB && input.type().components() >= 3;
            if (isColor) {
                if (outputTarget.isLinear() && !decodedBySampler) {
                    // Fallback for colors not stored as sRGB textures: constants, vertex colors, plain textures.
                    expression = "srgbToLinear(" + expression + ")";
                } else if (!outputTarget.isLinear() && decodedBySampler) {
                    // Gamma-space output keeps the authored sRGB values.
                    expression = "linearToSrgb(" + expression + ")";
                }
            } else if (decodedBySampler) {
                // Data packed into an sRGB texture's color channels: undo the sampler's decoding.
                expression = "linearToSrgb(" + expression + ")";
            }
            return expression;
        }

        private void finish() {
            boolean lightingContributed = false;
            for (Snippet snippet : snippets.get(Slot.LIGHTING)) {
                if (snippet.order() < 1000) {
                    lightingContributed = true;
                    break;
                }
            }
            if (!lightingContributed) {
                // Unlit models, or lit models without a lighting feature, show the surface color.
                snippet(Slot.LIGHTING, 0, "color.rgb = surface.baseColor.rgb;");
            }

            if (outputTarget == OutputTarget.LDR_TONEMAPPED) {
                include(ShaderStage.FRAGMENT, LIBRARY + "tonemap.glsl");
                uniform(ShaderStage.FRAGMENT, GlslType.FLOAT, "exposure");
                snippet(Slot.OUTPUT, 1000,
                        "fragColor = vec4(linearToSrgb(tonemapExponential(color.rgb, exposure)), color.a);");
            } else {
                snippet(Slot.OUTPUT, 1000, "fragColor = color;");
            }

            List<String> missing = new ArrayList<>();
            for (Requirement requirement : requirements) {
                if (!provided.contains(requirement.symbol())) {
                    missing.add(requirement.symbol() + ": " + requirement.reason());
                }
            }
            if (!missing.isEmpty()) {
                throw new ShaderCompositionException(String.format(
                        "Cannot compose shader for %s, %s, shading model %s:%n  %s", vertexFormat, materialFormat,
                        shadingModel.id(), String.join("\n  ", missing)));
            }
        }

        private ComposedShader render() {
            uniforms.add("projectionMatrix");
            uniforms.add("viewMatrix");
            uniforms.add("modelMatrix");
            uniforms.add("viewPosition");
            return new ComposedShader(renderVertex(), renderFragment(), Collections.unmodifiableSet(uniforms),
                    Collections.unmodifiableMap(samplerUnits),
                    tessellated ? renderTessControl() : null,
                    tessellated ? renderTessEvaluation() : null);
        }

        private String version() {
            return tessellated ? TESSELLATION_VERSION : VERSION;
        }

        private String renderVertex() {
            StringBuilder code = new StringBuilder(version()).append('\n');
            appendDefines(code);
            code.append(vertexFormat.toVertexShaderInputGLSL());
            code.append("\nuniform mat4 projectionMatrix;\nuniform mat4 viewMatrix;\nuniform mat4 modelMatrix;\n");
            appendUniforms(code, ShaderStage.VERTEX);
            code.append("\nout vec3 passWorldPos;\nout vec4 passViewPos;\n");
            for (Varying varying : varyings) {
                code.append(varying.qualifier()).append("out ").append(varying.type()).append(' ')
                        .append(varying.name()).append(";\n");
            }
            appendIncludes(code, ShaderStage.VERTEX);
            appendSnippets(code, Slot.VERTEX_DECLARATIONS, "");

            String localPosition = vertexFormat.hasElement(VertexElements.POSITION_2D)
                    ? "vec4(position, 0.0, 1.0)" : "vec4(position, 1.0)";
            code.append("\nvoid main() {\n")
                    .append("    vec4 localPosition = ").append(localPosition).append(";\n")
                    .append("    vec4 worldPosition = modelMatrix * localPosition;\n")
                    .append("    passWorldPos = worldPosition.xyz;\n")
                    .append("    passViewPos = viewMatrix * worldPosition;\n")
                    .append("    gl_Position = projectionMatrix * passViewPos;\n");
            for (Varying varying : varyings) {
                code.append("    ").append(varying.name()).append(" = ").append(varying.vertexExpression())
                        .append(";\n");
            }
            appendSnippets(code, Slot.VERTEX_MAIN, "    ");
            return code.append("}\n").toString();
        }

        /**
         * Passes every vertex output through to the evaluation stage (renamed with a {@code tcs_} prefix) and
         * computes the tessellation levels once per patch.
         * */
        private String renderTessControl() {
            StringBuilder code = new StringBuilder(version()).append('\n');
            appendDefines(code);
            code.append("\nlayout(vertices = 3) out;\n");
            code.append("\nuniform mat4 projectionMatrix;\nuniform mat4 viewMatrix;\nuniform vec3 viewPosition;\n");
            appendUniforms(code, ShaderStage.TESS_CONTROL);
            code.append("\nin vec3 passWorldPos[];\n");
            for (Varying varying : varyings) {
                code.append(varying.qualifier()).append("in ").append(varying.type()).append(' ')
                        .append(varying.name()).append("[];\n");
            }
            code.append("\nout vec3 tcs_passWorldPos[];\n");
            for (Varying varying : varyings) {
                code.append(varying.qualifier()).append("out ").append(varying.type()).append(" tcs_")
                        .append(varying.name()).append("[];\n");
            }
            appendIncludes(code, ShaderStage.TESS_CONTROL);
            appendSnippets(code, Slot.TESS_CONTROL_DECLARATIONS, "");

            code.append("\nvoid main() {\n")
                    .append("    tcs_passWorldPos[gl_InvocationID] = passWorldPos[gl_InvocationID];\n");
            for (Varying varying : varyings) {
                code.append("    tcs_").append(varying.name()).append("[gl_InvocationID] = ").append(varying.name())
                        .append("[gl_InvocationID];\n");
            }
            code.append("    if (gl_InvocationID == 0) {\n")
                    .append("        vec3 outerLevels = vec3(1.0);\n");
            appendSnippets(code, Slot.TESS_CONTROL, "        ");
            code.append("        gl_TessLevelOuter[0] = outerLevels.x;\n")
                    .append("        gl_TessLevelOuter[1] = outerLevels.y;\n")
                    .append("        gl_TessLevelOuter[2] = outerLevels.z;\n")
                    .append("        gl_TessLevelInner[0] = max(max(outerLevels.x, outerLevels.y), outerLevels.z);\n")
                    .append("    }\n");
            return code.append("}\n").toString();
        }

        /**
         * Interpolates the corners' outputs at each generated vertex, lets snippets move it, then projects it.
         * Fractional odd spacing changes the subdivision smoothly as levels change, so it does not pop.
         * */
        private String renderTessEvaluation() {
            StringBuilder code = new StringBuilder(version()).append('\n');
            appendDefines(code);
            code.append("\nlayout(triangles, fractional_odd_spacing, ccw) in;\n");
            code.append("\nuniform mat4 projectionMatrix;\nuniform mat4 viewMatrix;\nuniform vec3 viewPosition;\n");
            appendUniforms(code, ShaderStage.TESS_EVALUATION);
            code.append("\nin vec3 tcs_passWorldPos[];\n");
            for (Varying varying : varyings) {
                code.append(varying.qualifier()).append("in ").append(varying.type()).append(" tcs_")
                        .append(varying.name()).append("[];\n");
            }
            code.append("\nout vec3 passWorldPos;\nout vec4 passViewPos;\n");
            for (Varying varying : varyings) {
                code.append(varying.qualifier()).append("out ").append(varying.type()).append(' ')
                        .append(varying.name()).append(";\n");
            }
            // Shared edges are evaluated by two patches with their corners in different orders. precise keeps the
            // compiler from fusing or reordering the arithmetic differently in each, which would open cracks.
            code.append("\nprecise gl_Position;\n");
            appendIncludes(code, ShaderStage.TESS_EVALUATION);
            appendSnippets(code, Slot.TESS_EVALUATION_DECLARATIONS, "");

            code.append("\nvoid main() {\n")
                    .append("    vec3 tessCoord = gl_TessCoord;\n")
                    .append("    precise vec4 worldPosition = vec4(").append(interpolate("tcs_passWorldPos"))
                    .append(", 1.0);\n");
            for (Varying varying : varyings) {
                String corners = "tcs_" + varying.name();
                code.append("    ").append(varying.name()).append(" = ")
                        .append(varying.flat() ? corners + "[0]" : interpolate(corners)).append(";\n");
            }
            appendSnippets(code, Slot.TESS_EVALUATION, "    ");
            code.append("    passWorldPos = worldPosition.xyz;\n")
                    .append("    passViewPos = viewMatrix * worldPosition;\n")
                    .append("    gl_Position = projectionMatrix * passViewPos;\n");
            return code.append("}\n").toString();
        }

        private static String interpolate(String corners) {
            return "tessCoord.x * " + corners + "[0] + tessCoord.y * " + corners + "[1] + tessCoord.z * " + corners
                    + "[2]";
        }

        private String renderFragment() {
            StringBuilder code = new StringBuilder(version()).append('\n');
            appendDefines(code);
            code.append("\nin vec3 passWorldPos;\nin vec4 passViewPos;\n");
            for (Varying varying : varyings) {
                code.append(varying.qualifier()).append("in ").append(varying.type()).append(' ')
                        .append(varying.name()).append(";\n");
            }
            code.append("\nout vec4 fragColor;\n\nuniform vec3 viewPosition;\n");
            appendUniforms(code, ShaderStage.FRAGMENT);
            appendSurface(code);
            appendIncludes(code, ShaderStage.FRAGMENT);
            appendSnippets(code, Slot.FRAGMENT_DECLARATIONS, "");

            code.append("\nvoid main() {\n")
                    .append("    Surface surface = defaultSurface();\n")
                    .append("    surface.position = passWorldPos;\n")
                    .append("    vec3 viewDir = normalize(viewPosition - passWorldPos);\n");
            appendSnippets(code, Slot.SURFACE, "    ");
            code.append("    vec4 color = vec4(0.0, 0.0, 0.0, surface.baseColor.a);\n");
            appendSnippets(code, Slot.LIGHTING, "    ");
            appendSnippets(code, Slot.POST, "    ");
            appendSnippets(code, Slot.OUTPUT, "    ");
            return code.append("}\n").toString();
        }

        private void appendDefines(StringBuilder code) {
            for (Map.Entry<String, String> define : defines.entrySet()) {
                code.append("#define ").append(define.getKey());
                if (!define.getValue().isEmpty()) {
                    code.append(' ').append(define.getValue());
                }
                code.append('\n');
            }
        }

        private void appendUniforms(StringBuilder code, ShaderStage stage) {
            for (Map.Entry<String, GlslType> uniform : uniformDeclarations.get(stage).entrySet()) {
                code.append("uniform ").append(uniform.getValue().glsl()).append(' ').append(uniform.getKey())
                        .append(";\n");
            }
        }

        private void appendSurface(StringBuilder code) {
            List<SurfaceField> fields = new ArrayList<>();
            fields.add(new SurfaceField("vec3", "position", "vec3(0.0)"));
            fields.add(new SurfaceField("vec3", "normal", "vec3(0.0, 1.0, 0.0)"));
            for (SurfaceInput<?> input : SurfaceInputs.all()) {
                // The normal map perturbs surface.normal instead of having a field.
                if (!input.equals(SurfaceInputs.NORMAL)) {
                    fields.add(new SurfaceField(input.type().glsl(), input.name(), input.defaultGlsl()));
                }
            }
            fields.addAll(surfaceFields);

            code.append("\nstruct Surface {\n");
            for (SurfaceField field : fields) {
                code.append("    ").append(field.type()).append(' ').append(field.name()).append(";\n");
            }
            code.append("};\n\nSurface defaultSurface() {\n    Surface surface;\n");
            for (SurfaceField field : fields) {
                code.append("    surface.").append(field.name()).append(" = ").append(field.defaultGlsl())
                        .append(";\n");
            }
            code.append("    return surface;\n}\n\n")
                    .append("struct LightSample {\n")
                    .append("    vec3 direction;  // from the surface towards the light\n")
                    .append("    vec3 radiance;\n")
                    .append("};\n");
        }

        private void appendIncludes(StringBuilder code, ShaderStage stage) {
            Set<String> included = new HashSet<>();
            for (String resource : includes.get(stage)) {
                appendInclude(code, resource, included);
            }
        }

        private void appendInclude(StringBuilder code, String resource, Set<String> included) {
            if (!included.add(resource)) {
                return;
            }
            String source = IOUtils.readResource(resource, null);
            if (source == null) {
                throw new ShaderCompositionException("Unable to read shader library " + resource);
            }
            StringBuilder resolved = new StringBuilder();
            Matcher matcher = INCLUDE_PATTERN.matcher(source);
            int last = 0;
            while (matcher.find()) {
                resolved.append(source, last, matcher.start());
                StringBuilder nested = new StringBuilder();
                appendInclude(nested, matcher.group(1), included);
                resolved.append(nested);
                last = matcher.end();
            }
            resolved.append(source.substring(last));

            code.append("\n// ---- ").append(resource).append(" ----\n").append(resolved);
            if (resolved.length() > 0 && resolved.charAt(resolved.length() - 1) != '\n') {
                code.append('\n');
            }
        }

        private void appendSnippets(StringBuilder code, Slot slot, String indent) {
            List<Snippet> sorted = new ArrayList<>(snippets.get(slot));
            sorted.sort(Comparator.comparingInt(Snippet::order).thenComparingInt(Snippet::sequence));
            for (Snippet snippet : sorted) {
                for (String line : snippet.glsl().split("\n")) {
                    code.append(indent).append(line).append('\n');
                }
            }
        }
    }
}
