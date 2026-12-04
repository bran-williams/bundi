package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.material.*;
import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.bundi.engine.shader.modular.features.BillboardFeature;
import com.branwilliams.bundi.engine.shader.modular.features.FogFeature;
import com.branwilliams.bundi.engine.shader.modular.features.LightingFeature;
import com.branwilliams.bundi.engine.shader.Environment;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests shader composition without an OpenGL context.
 */
public class ShaderComposerTest {

    private static final Environment ENVIRONMENT = new Environment(null, null, null, null);

    private static final MaterialFormat TEXTURED = MaterialFormat.builder()
            .texture(SurfaceInputs.BASE_COLOR)
            .texture(SurfaceInputs.NORMAL)
            .build();

    private static ComposedShader compose(VertexFormat<?> vertexFormat, MaterialFormat materialFormat,
                                          ShadingModel model, List<ShaderFeature> features, OutputTarget output) {
        return ShaderComposer.compose(vertexFormat, materialFormat, model, features, output);
    }

    private static int count(String haystack, String needle) {
        int count = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            count++;
        }
        return count;
    }

    @Test
    public void testTessellationStagesPassVaryingsThrough() {
        ShaderFeature tessellate = new ShaderFeature() {
            @Override
            public String key() {
                return "testTessellation";
            }

            @Override
            public void contribute(ShaderBuildContext ctx) {
                ctx.enableTessellation();
                ctx.uniform(ShaderStage.TESS_CONTROL, GlslType.FLOAT, "level");
                ctx.uniform(ShaderStage.TESS_EVALUATION, GlslType.FLOAT, "lift");
                ctx.flatVarying(GlslType.FLOAT, "passFlag", "1.0");
                ctx.snippet(Slot.TESS_CONTROL, 0, "outerLevels = vec3(level);");
                ctx.snippet(Slot.TESS_EVALUATION, 0, "worldPosition.y += lift;");
            }
        };
        ComposedShader flat = compose(VertexFormat.POSITION_UV_NORMAL, TEXTURED, ShadingModels.PBR,
                Collections.emptyList(), OutputTarget.HDR);
        assertFalse(flat.isTessellated());
        assertNull(flat.tessControlSource());
        assertTrue(flat.vertexSource().startsWith("#version 330 core"));

        ComposedShader shader = compose(VertexFormat.POSITION_UV_NORMAL, TEXTURED, ShadingModels.PBR,
                Collections.singletonList(tessellate), OutputTarget.HDR);
        assertTrue(shader.isTessellated());
        assertTrue(shader.vertexSource().startsWith("#version 400 core"));
        assertTrue(shader.fragmentSource().startsWith("#version 400 core"));

        String control = shader.tessControlSource();
        assertTrue(control.contains("uniform float level;"), control);
        assertTrue(control.contains("in vec3 passNormal[];"), control);
        assertTrue(control.contains("out vec3 tcs_passNormal[];"), control);
        assertTrue(control.contains("flat in float passFlag[];"), control);
        assertTrue(control.contains("tcs_passWorldPos[gl_InvocationID] = passWorldPos[gl_InvocationID];"), control);
        assertTrue(control.indexOf("outerLevels = vec3(level);") < control.indexOf("gl_TessLevelOuter[0]"), control);
        assertFalse(control.contains("uniform float lift;"), "uniforms go to the stage that declares them");

        String evaluation = shader.tessEvaluationSource();
        assertTrue(evaluation.contains("in vec3 tcs_passNormal[];"), evaluation);
        assertTrue(evaluation.contains("out vec3 passNormal;"), evaluation);
        assertTrue(evaluation.contains("passTextureCoordinates = tessCoord.x * tcs_passTextureCoordinates[0] + "
                + "tessCoord.y * tcs_passTextureCoordinates[1] + tessCoord.z * tcs_passTextureCoordinates[2];"),
                evaluation);
        assertTrue(evaluation.contains("passFlag = tcs_passFlag[0];"), evaluation);
        int lift = evaluation.indexOf("worldPosition.y += lift;");
        assertTrue(lift > evaluation.indexOf("passNormal = "), "snippets see the interpolated varyings");
        assertTrue(lift < evaluation.indexOf("passWorldPos = worldPosition.xyz;"), "and move the position first");

        // The fragment stage reads the same varyings, now written by the evaluation stage.
        assertTrue(shader.fragmentSource().contains("in vec3 passNormal;"));
        assertTrue(shader.uniforms().containsAll(Arrays.asList("level", "lift")));
    }

    @Test
    public void testLibrariesAreIncludedOnce() {
        ComposedShader shader = compose(VertexFormat.POSITION_UV_NORMAL, TEXTURED, ShadingModels.PBR,
                Arrays.asList(new LightingFeature(() -> ENVIRONMENT), new FogFeature(() -> ENVIRONMENT)),
                OutputTarget.LDR_TONEMAPPED);
        String fragment = shader.fragmentSource();
        assertEquals(1, count(fragment, "vec3 srgbToLinear(vec3 color)"));
        assertEquals(1, count(fragment, "vec3 shadeLight(Surface surface"));
        assertEquals(1, count(fragment, "vec3 shadePointLights(Surface surface"));
        assertEquals(1, count(fragment, "vec3 applyFog("));
        assertEquals(1, count(fragment, "vec3 tonemapExponential("));
    }

    @Test
    public void testSurfaceIsFilledInSlotOrder() {
        ComposedShader shader = compose(VertexFormat.POSITION_UV_NORMAL, TEXTURED, ShadingModels.BLINN_PHONG,
                Collections.singletonList(new LightingFeature(() -> ENVIRONMENT)), OutputTarget.DIRECT);
        String fragment = shader.fragmentSource();
        int geometricNormal = fragment.indexOf("vec3 geometricNormal =");
        int sample = fragment.indexOf("vec4 tex_baseColor = texture(material_baseColor, passTextureCoordinates);");
        int baseColor = fragment.indexOf("surface.baseColor = tex_baseColor.rgba;");
        int normalMap = fragment.indexOf("surface.normal = applyNormalMapDerivatives(");
        int lighting = fragment.indexOf("color.rgb += shadeAmbient(");
        int emissive = fragment.indexOf("color.rgb += surface.emissive;");
        int output = fragment.indexOf("fragColor = color;");
        assertTrue(geometricNormal > 0 && geometricNormal < sample && sample < baseColor && baseColor < normalMap
                && normalMap < lighting && lighting < emissive && emissive < output, fragment);
    }

    @Test
    public void testTangentsAreUsedWhenAvailable() {
        ComposedShader shader = compose(VertexFormat.POSITION_UV_NORMAL_TANGENT, TEXTURED, ShadingModels.PBR,
                Collections.emptyList(), OutputTarget.HDR);
        assertTrue(shader.fragmentSource().contains("applyNormalMap(geometricNormal, passTangent, tangentNormal)"));
        assertTrue(shader.vertexSource().contains("passTangent = mat3(modelMatrix) * tangent;"));
    }

    @Test
    public void testSrgbInputsAreDecodedOnlyForLinearOutputs() {
        ComposedShader direct = compose(VertexFormat.POSITION_UV_NORMAL, TEXTURED, ShadingModels.PBR,
                Collections.emptyList(), OutputTarget.DIRECT);
        ComposedShader hdr = compose(VertexFormat.POSITION_UV_NORMAL, TEXTURED, ShadingModels.PBR,
                Collections.emptyList(), OutputTarget.HDR);
        assertTrue(direct.fragmentSource().contains("surface.baseColor = tex_baseColor.rgba;"));
        assertTrue(hdr.fragmentSource().contains("surface.baseColor = srgbToLinear(tex_baseColor.rgba);"));
    }

    @Test
    public void testSrgbTexturesAreDecodedBySamplerAndReencodedForDirectOutput() {
        MaterialFormat srgb = MaterialFormat.builder()
                .texture(SurfaceInputs.BASE_COLOR, true)
                .texture(SurfaceInputs.EMISSIVE)
                .build();
        assertTrue(srgb.getSlot("baseColor").srgb());
        assertFalse(srgb.getSlot("emissive").srgb());

        String hdr = compose(VertexFormat.POSITION_UV_NORMAL, srgb, ShadingModels.PBR, Collections.emptyList(),
                OutputTarget.HDR).fragmentSource();
        // Decoded by the sampler: used as-is. The plain emissive texture falls back to decoding in the shader.
        assertTrue(hdr.contains("surface.baseColor = tex_baseColor.rgba;"), hdr);
        assertTrue(hdr.contains("surface.emissive = srgbToLinear(tex_emissive.rgb);"), hdr);

        String direct = compose(VertexFormat.POSITION_UV_NORMAL, srgb, ShadingModels.BLINN_PHONG,
                Collections.emptyList(), OutputTarget.DIRECT).fragmentSource();
        // Gamma-space output gets the authored sRGB values back.
        assertTrue(direct.contains("surface.baseColor = linearToSrgb(tex_baseColor.rgba);"), direct);
        assertTrue(direct.contains("surface.emissive = tex_emissive.rgb;"), direct);
    }

    @Test
    public void testLinearDataInSrgbTexturesIsReencoded() {
        MaterialFormat packed = MaterialFormat.builder()
                .slot("albedoRough", true)
                .texture(SurfaceInputs.BASE_COLOR, "albedoRough", "rgb")
                .texture(SurfaceInputs.ROUGHNESS, "albedoRough", "a")
                .texture(SurfaceInputs.AO, "albedoRough", "g")
                .build();
        String fragment = compose(VertexFormat.POSITION_UV_NORMAL, packed, ShadingModels.PBR,
                Collections.emptyList(), OutputTarget.HDR).fragmentSource();
        assertTrue(fragment.contains("surface.baseColor = vec4(tex_albedoRough.rgb, 1.0);"), fragment);
        // Alpha is never decoded by the sampler; color channels holding data are re-encoded.
        assertTrue(fragment.contains("surface.roughness = tex_albedoRough.a;"), fragment);
        assertTrue(fragment.contains("surface.ao = linearToSrgb(tex_albedoRough.g);"), fragment);
    }

    @Test
    public void testSlotsCannotBeBothSrgbAndLinear() {
        assertThrows(IllegalArgumentException.class, () -> MaterialFormat.builder()
                .slot("albedo", true).slot("albedo", false));
    }

    @Test
    public void testPackedTexturesAreSampledOnce() {
        MaterialFormat packed = MaterialFormat.builder()
                .texture(SurfaceInputs.BASE_COLOR, "albedoMetal", "rgb")
                .texture(SurfaceInputs.METALLIC, "albedoMetal", "a")
                .texture(SurfaceInputs.NORMAL, "normalRough", "rgb")
                .texture(SurfaceInputs.ROUGHNESS, "normalRough", "a")
                .build();
        assertEquals(2, packed.getSlots().size());

        String fragment = compose(VertexFormat.POSITION_UV_NORMAL, packed, ShadingModels.PBR,
                Collections.emptyList(), OutputTarget.HDR).fragmentSource();
        assertEquals(1, count(fragment, "texture(material_albedoMetal, passTextureCoordinates)"));
        assertTrue(fragment.contains("surface.baseColor = srgbToLinear(vec4(tex_albedoMetal.rgb, 1.0));"));
        assertTrue(fragment.contains("surface.metallic = tex_albedoMetal.a;"));
        assertTrue(fragment.contains("surface.roughness = tex_normalRough.a;"));
    }

    @Test
    public void testTriplanarMappingDoesNotNeedUvs() {
        MaterialFormat triplanar = TEXTURED.toBuilder().mapping(TextureMapping.TRIPLANAR).build();
        ComposedShader shader = compose(VertexFormat.POSITION_NORMAL, triplanar, ShadingModels.PBR,
                Collections.emptyList(), OutputTarget.HDR);
        String fragment = shader.fragmentSource();
        assertTrue(fragment.contains("TriplanarCoords triplanar = computeTriplanar("));
        assertTrue(fragment.contains("sampleTriplanar(material_baseColor, triplanar)"));
        assertTrue(fragment.contains("surface.normal = sampleTriplanarNormal(material_normalMap, triplanar, "
                + "geometricNormal);"));
        assertTrue(shader.uniforms().contains("material_triplanarTile"));
    }

    @Test
    public void testUvTexturesWithoutUvsFailWithAReadableError() {
        ShaderCompositionException e = assertThrows(ShaderCompositionException.class, () ->
                compose(VertexFormat.POSITION_NORMAL, TEXTURED, ShadingModels.PBR, Collections.emptyList(),
                        OutputTarget.HDR));
        assertTrue(e.getMessage().contains("passTextureCoordinates"), e.getMessage());
        assertTrue(e.getMessage().contains("use triplanar mapping"), e.getMessage());
    }

    @Test
    public void testFeatureRequirementsAreValidated() {
        ShaderFeature needsColor = new ShaderFeature() {
            @Override
            public String key() {
                return "needsColor";
            }

            @Override
            public void contribute(ShaderBuildContext ctx) {
                ctx.requires("passColor", "tints by vertex color");
            }
        };
        assertThrows(ShaderCompositionException.class, () -> compose(VertexFormat.POSITION_NORMAL,
                MaterialFormat.EMPTY, ShadingModels.UNLIT, Collections.singletonList(needsColor), OutputTarget.DIRECT));
        assertDoesNotThrow(() -> compose(VertexFormat.POSITION_NORMAL_COLOR, MaterialFormat.EMPTY,
                ShadingModels.UNLIT, Collections.singletonList(needsColor), OutputTarget.DIRECT));
    }

    @Test
    public void testUnlitModelsIgnoreLighting() {
        String fragment = compose(VertexFormat.POSITION_UV, MaterialFormat.EMPTY, ShadingModels.UNLIT,
                Collections.singletonList(new LightingFeature(() -> ENVIRONMENT)), OutputTarget.DIRECT)
                .fragmentSource();
        assertFalse(fragment.contains("shadeLight"));
        assertTrue(fragment.contains("color.rgb = surface.baseColor.rgb;"));
    }

    @Test
    public void testCustomInputsBecomeSurfaceFields() {
        SurfaceInput<Float> wetness = SurfaceInput.custom("wetness", GlslType.FLOAT, "0.0", ColorSpace.LINEAR);
        MaterialFormat format = MaterialFormat.builder().constant(wetness).build();
        ComposedShader shader = compose(VertexFormat.POSITION_NORMAL, format, ShadingModels.PBR,
                Collections.emptyList(), OutputTarget.HDR);
        assertTrue(shader.fragmentSource().contains("    float wetness;"));
        assertTrue(shader.fragmentSource().contains("surface.wetness = material_wetness;"));
        assertTrue(shader.uniforms().contains("material_wetness"));
    }

    @Test
    public void testBillboardOverridesThePosition() {
        String vertex = compose(VertexFormat.POSITION_2D_UV, MaterialFormat.EMPTY, ShadingModels.UNLIT,
                Collections.singletonList(new BillboardFeature()), OutputTarget.DIRECT).vertexSource();
        assertTrue(vertex.contains("vec4 localPosition = vec4(position, 0.0, 1.0);"));
        assertTrue(vertex.indexOf("gl_Position = projectionMatrix * passViewPos;")
                < vertex.indexOf("mat4 billboardModelView"));
    }

    @Test
    public void testShaderKeysAreStructural() {
        MaterialFormat a = MaterialFormat.builder().texture(SurfaceInputs.BASE_COLOR).build();
        MaterialFormat b = MaterialFormat.builder().texture(SurfaceInputs.BASE_COLOR).build();
        List<ShaderFeature> features = Collections.singletonList(new LightingFeature(() -> ENVIRONMENT, 2, 4));
        List<ShaderFeature> sameFeatures = Collections.singletonList(new LightingFeature(() -> ENVIRONMENT, 2, 4));

        assertEquals(ShaderKey.of(new VertexFormat<>(VertexElements.POSITION, VertexElements.UV), a,
                        ShadingModels.PBR, features, OutputTarget.HDR),
                ShaderKey.of(VertexFormat.POSITION_UV, b, ShadingModels.PBR, sameFeatures, OutputTarget.HDR));
        assertNotEquals(ShaderKey.of(VertexFormat.POSITION_UV, a, ShadingModels.PBR, features, OutputTarget.HDR),
                ShaderKey.of(VertexFormat.POSITION_UV, a, ShadingModels.BLINN_PHONG, features, OutputTarget.HDR));
    }

    @Test
    public void testMaterialBuilderDerivesItsFormat() {
        Material material = Material.builder(ShadingModels.PBR)
                .constant(SurfaceInputs.ROUGHNESS, 0.25F)
                .constant(SurfaceInputs.EMISSIVE, new Vector3f(1F))
                .triplanar(0.5F, 8F)
                .build();
        assertEquals(TextureMapping.TRIPLANAR, material.getMaterialFormat().getMapping());
        assertEquals(new InputSource.Constant(), material.getMaterialFormat().getSource(SurfaceInputs.ROUGHNESS));
        assertEquals(0.25F, material.getConstant(SurfaceInputs.ROUGHNESS));
        assertEquals(8F, material.getTriplanarSharpness());
        // A constant of the wrong type is rejected at runtime even when generics are bypassed.
        @SuppressWarnings({"unchecked", "rawtypes"})
        SurfaceInput<Vector3f> wrongType = (SurfaceInput) SurfaceInputs.ROUGHNESS;
        assertThrows(IllegalArgumentException.class, () ->
                Material.builder(ShadingModels.PBR).constant(wrongType, new Vector3f()));
    }

    @Test
    public void testMaterialTextureSlotZeroAndEquality() {
        Material a = new Material();
        assertNull(a.getTexture(0));
        Material b = new Material();
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        a.setProperty("x", 1);
        assertNotEquals(a, b);
    }
}
