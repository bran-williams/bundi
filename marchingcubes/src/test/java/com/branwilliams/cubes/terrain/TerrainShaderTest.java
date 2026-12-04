package com.branwilliams.cubes.terrain;

import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.material.MaterialFormat;
import com.branwilliams.bundi.engine.shader.Environment;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.bundi.engine.shader.modular.*;
import com.branwilliams.bundi.engine.shader.modular.features.FogFeature;
import com.branwilliams.bundi.engine.shader.modular.features.LightingFeature;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.lwjgl.opengl.GL;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.GL_TRUE;

/**
 * The terrain material feature composes and compiles for every shading model and output target, flat and displaced
 * (tessellated, which needs an OpenGL 4.0 context).
 */
public class TerrainShaderTest {

    private static final Environment ENVIRONMENT = new Environment(null, null, null, null);

    private static final List<ShaderFeature> FEATURES = Arrays.asList(new LightingFeature(() -> ENVIRONMENT),
            new FogFeature(() -> ENVIRONMENT), new TerrainMaterialFeature(() -> null, 4F));

    private static final TerrainMaterialFeature DISPLACED_TERRAIN = new TerrainMaterialFeature(() -> null, 4F,
            TerrainMaterialFeature.DEFAULT_HEIGHT_BLEND_CONTRAST, TerrainDisplacementSettings.defaults(1F));

    private static final List<ShaderFeature> DISPLACED_FEATURES = Arrays.asList(
            new LightingFeature(() -> ENVIRONMENT), new FogFeature(() -> ENVIRONMENT), DISPLACED_TERRAIN);

    /** As the cubes scene sets it up: baked light provides the ambient term. */
    private static final List<ShaderFeature> BAKED_FEATURES = Arrays.asList(
            new LightingFeature(() -> ENVIRONMENT).ambient(false), new BakedLightFeature(() -> ENVIRONMENT),
            new FogFeature(() -> ENVIRONMENT), new TerrainMaterialFeature(() -> null, 4F));

    private static final List<ShaderFeature> BAKED_DISPLACED_FEATURES = Arrays.asList(
            new LightingFeature(() -> ENVIRONMENT).ambient(false), new BakedLightFeature(() -> ENVIRONMENT),
            new FogFeature(() -> ENVIRONMENT), DISPLACED_TERRAIN);

    private static final MaterialFormat FORMAT = Material.builder(ShadingModels.PBR).build().getMaterialFormat();

    private static long window;

    private static boolean tessellationSupported;

    @BeforeAll
    public static void createContext() {
        if (!glfwInit()) {
            return;
        }
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GL_TRUE);
        // The same versions the engine's window asks for.
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1);
        window = glfwCreateWindow(64, 64, "terrain shader test", 0, 0);
        if (window == 0) {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
            window = glfwCreateWindow(64, 64, "terrain shader test", 0, 0);
        }
        if (window != 0) {
            glfwMakeContextCurrent(window);
            tessellationSupported = GL.createCapabilities().OpenGL40;
        }
    }

    @AfterAll
    public static void destroyContext() {
        if (window != 0) {
            glfwDestroyWindow(window);
            glfwTerminate();
        }
    }

    @Test
    public void testComposition() {
        ComposedShader shader = ShaderComposer.compose(TerrainVertexElements.TERRAIN_FORMAT, FORMAT,
                ShadingModels.PBR, FEATURES, OutputTarget.HDR);
        assertTrue(shader.vertexSource().contains("flat out vec3 passMaterialIds;"), shader.vertexSource());
        assertTrue(shader.fragmentSource().contains("flat in vec3 passMaterialIds;"));
        assertTrue(shader.fragmentSource().contains("in vec3 passMaterialWeights;"));
        assertTrue(shader.fragmentSource().contains("uniform sampler2DArray terrain_albedo;"));
        assertTrue(shader.fragmentSource().contains("surface.baseColor = vec4(terrain.albedo, 1.0);"));
        assertEquals(13, shader.samplerUnits().get("terrain_albedo"));

        String direct = ShaderComposer.compose(TerrainVertexElements.TERRAIN_FORMAT, FORMAT,
                ShadingModels.BLINN_PHONG, FEATURES, OutputTarget.DIRECT).fragmentSource();
        assertTrue(direct.contains("surface.baseColor = vec4(linearToSrgb(terrain.albedo), 1.0);"));

        // Meshes without terrain attributes are unaffected.
        String plain = ShaderComposer.compose(VertexFormat.POSITION_NORMAL, FORMAT, ShadingModels.PBR, FEATURES,
                OutputTarget.HDR).fragmentSource();
        assertFalse(plain.contains("sampleTerrain"));
        assertFalse(shader.isTessellated());
    }

    @Test
    public void testDisplacedComposition() {
        ComposedShader shader = ShaderComposer.compose(TerrainVertexElements.TERRAIN_FORMAT, FORMAT,
                ShadingModels.PBR, DISPLACED_FEATURES, OutputTarget.HDR);
        assertTrue(shader.isTessellated());
        for (String source : Arrays.asList(shader.vertexSource(), shader.tessControlSource(),
                shader.tessEvaluationSource(), shader.fragmentSource())) {
            assertTrue(source.startsWith("#version 400 core"), source);
        }

        String control = shader.tessControlSource();
        assertTrue(control.contains("layout(vertices = 3) out;"), control);
        assertTrue(control.contains("flat in vec3 passMaterialIds[];"), control);
        assertTrue(control.contains("flat out vec3 tcs_passMaterialIds[];"), control);
        assertTrue(control.contains("tcs_passNormal[gl_InvocationID] = passNormal[gl_InvocationID];"), control);
        // Edge i is opposite corner i.
        assertTrue(control.contains("terrainEdgeLevel(passWorldPos[1], passWorldPos[2]"), control);
        assertTrue(control.contains("gl_TessLevelOuter[0] = outerLevels.x;"), control);

        String evaluation = shader.tessEvaluationSource();
        assertTrue(evaluation.contains("layout(triangles, fractional_odd_spacing, ccw) in;"), evaluation);
        assertTrue(evaluation.contains("precise gl_Position;"), evaluation);
        assertTrue(evaluation.contains("passNormal = tessCoord.x * tcs_passNormal[0]"), evaluation);
        // Flat values come from one corner rather than being interpolated.
        assertTrue(evaluation.contains("passMaterialIds = tcs_passMaterialIds[0];"), evaluation);
        assertTrue(evaluation.contains("worldPosition.xyz += terrainNormal * terrainDisplacement("
                + "passTerrainPosition"), evaluation);
        assertTrue(evaluation.indexOf("terrainDisplacement(passTerrainPosition")
                < evaluation.indexOf("gl_Position = projectionMatrix * passViewPos;"), evaluation);

        // Textures are sampled at the undisplaced position, where the heights were read.
        String fragment = shader.fragmentSource();
        assertTrue(fragment.contains("sampleTerrain(passTerrainPosition, geometricNormal"), fragment);
        assertTrue(shader.uniforms().contains("terrain_displacement[1]"));
        assertTrue(shader.uniforms().contains("terrain_tessPixelsPerUnit"));

        // Other meshes in the same pass are not tessellated.
        assertFalse(ShaderComposer.compose(VertexFormat.POSITION_NORMAL, FORMAT, ShadingModels.PBR,
                DISPLACED_FEATURES, OutputTarget.HDR).isTessellated());
    }

    @Test
    public void testBakedLightComposition() {
        for (ShadingModel model : Arrays.asList(ShadingModels.PBR, ShadingModels.BLINN_PHONG)) {
            ComposedShader shader = ShaderComposer.compose(TerrainVertexElements.TERRAIN_FORMAT, FORMAT, model,
                    BAKED_FEATURES, OutputTarget.HDR);
            String fragment = shader.fragmentSource();
            assertTrue(fragment.contains("in vec4 passBakedLight;"), fragment);
            assertTrue(fragment.contains("color.rgb += shadeAmbient(surface, viewDir, "
                    + "bakedLightIrradiance(passBakedLight));"), fragment);
            assertTrue(fragment.contains("surface.directVisibility = bakedLightSunVisibility(passBakedLight);"),
                    fragment);
            assertTrue(fragment.contains("return result * surface.directVisibility;"), fragment);
            assertFalse(fragment.contains("shadeAmbient(surface, viewDir, ambientColor)"),
                    "LightingFeature's ambient term is left out");
            // The surface is filled in (order 35) before the sun visibility (45) and lighting reads it.
            assertTrue(fragment.indexOf("TerrainSurface terrain") < fragment.indexOf("bakedLightSunVisibility(pass"));
            assertTrue(shader.uniforms().contains("bakedLight_enabled"));
            assertTrue(shader.uniforms().contains("bakedLight_debug"));
        }

        // Meshes without baked light still get the plain ambient term.
        String plain = ShaderComposer.compose(VertexFormat.POSITION_NORMAL, FORMAT, ShadingModels.PBR,
                BAKED_FEATURES, OutputTarget.HDR).fragmentSource();
        assertTrue(plain.contains("color.rgb += shadeAmbient(surface, viewDir, bakedLight_skyColor);"), plain);
        assertFalse(plain.contains("bakedLightIrradiance"));

        // Other scenes keep LightingFeature's ambient term.
        String defaults = ShaderComposer.compose(TerrainVertexElements.TERRAIN_FORMAT, FORMAT, ShadingModels.PBR,
                FEATURES, OutputTarget.HDR).fragmentSource();
        assertTrue(defaults.contains("color.rgb += shadeAmbient(surface, viewDir, ambientColor);"), defaults);
    }

    @Test
    public void testWaterShadersCompile() throws Throwable {
        assumeTrue(window != 0, "No OpenGL context available");
        com.branwilliams.cubes.water.WaterShaders.surface().destroy();
        if (tessellationSupported) {
            com.branwilliams.cubes.water.WaterShaders.displacedSurface().destroy();
        }
        com.branwilliams.cubes.water.WaterShaders.underwater().destroy();
        com.branwilliams.cubes.water.WaterShaders.spray().destroy();
        new com.branwilliams.cubes.water.WaterTextures(1L).destroy();
        new com.branwilliams.cubes.water.WetnessVolume().destroy();
        // Wet terrain, in both lit shading models, with and without baked light.
        List<ShaderFeature> wet = new java.util.ArrayList<>(BAKED_FEATURES);
        wet.add(new WetnessFeature(() -> null, 1F));
        for (ShadingModel model : Arrays.asList(ShadingModels.BLINN_PHONG, ShadingModels.PBR)) {
            ModularShaderProgram program = new ModularShaderProgram(TerrainVertexElements.TERRAIN_FORMAT, FORMAT,
                    model, wet, OutputTarget.HDR);
            assertTrue(program.hasUniform("wetness_origin"), model.id());
            program.destroy();
        }
    }

    @Test
    public void testGrassAndBrushShadersCompile() throws Throwable {
        assumeTrue(window != 0, "No OpenGL context available");
        com.branwilliams.bundi.engine.shader.ShaderProgram grass =
                com.branwilliams.cubes.grass.GrassRenderPass.createProgram();
        // The uniforms the pass relies on survived compilation.
        for (String uniform : new String[] {"clumpDivisor", "patchOrigin", "positionExtent", "densityDistances",
                "interactor", "materialLayers", "terrainAlbedo", "sunRadiance", "bakedLight_skyColor", "fogColor",
                "alphaCutoff", "groundColorAmount"}) {
            assertTrue(grass.hasUniform(uniform), uniform);
        }
        grass.destroy();
        com.branwilliams.cubes.pipeline.BrushRenderPass.createProgram().destroy();
    }

    @Test
    public void testBakedLightCompiles() throws Throwable {
        assumeTrue(window != 0, "No OpenGL context available");
        for (ShadingModel model : Arrays.asList(ShadingModels.UNLIT, ShadingModels.BLINN_PHONG, ShadingModels.PBR)) {
            for (OutputTarget output : OutputTarget.values()) {
                new ModularShaderProgram(TerrainVertexElements.TERRAIN_FORMAT, FORMAT, model, BAKED_FEATURES,
                        output).destroy();
                new ModularShaderProgram(VertexFormat.POSITION_NORMAL, FORMAT, model, BAKED_FEATURES, output)
                        .destroy();
                if (tessellationSupported) {
                    ModularShaderProgram displaced = new ModularShaderProgram(TerrainVertexElements.TERRAIN_FORMAT,
                            FORMAT, model, BAKED_DISPLACED_FEATURES, output);
                    if (model.isLit()) {
                        assertTrue(displaced.hasUniform("bakedLight_skyScale"), model.id() + " " + output);
                    }
                    displaced.destroy();
                }
            }
        }
    }

    @Test
    public void testCompilesForEveryModelAndOutput() throws Throwable {
        assumeTrue(window != 0, "No OpenGL context available");
        for (ShadingModel model : Arrays.asList(ShadingModels.UNLIT, ShadingModels.BLINN_PHONG, ShadingModels.PBR)) {
            for (OutputTarget output : OutputTarget.values()) {
                ModularShaderProgram program = new ModularShaderProgram(TerrainVertexElements.TERRAIN_FORMAT,
                        FORMAT, model, FEATURES, output);
                program.destroy();
            }
        }
    }

    @Test
    public void testDisplacedCompilesForEveryModelAndOutput() throws Throwable {
        assumeTrue(window != 0 && tessellationSupported, "No OpenGL 4.0 context available");
        for (ShadingModel model : Arrays.asList(ShadingModels.UNLIT, ShadingModels.BLINN_PHONG, ShadingModels.PBR)) {
            for (OutputTarget output : OutputTarget.values()) {
                ModularShaderProgram program = new ModularShaderProgram(TerrainVertexElements.TERRAIN_FORMAT,
                        FORMAT, model, DISPLACED_FEATURES, output);
                assertTrue(program.isTessellated());
                assertTrue(program.hasUniform("terrain_tessPixelsPerUnit"), model.id() + " " + output);
                assertTrue(program.hasUniform("terrain_displacementStrength"), model.id() + " " + output);
                program.destroy();
            }
        }
    }
}
