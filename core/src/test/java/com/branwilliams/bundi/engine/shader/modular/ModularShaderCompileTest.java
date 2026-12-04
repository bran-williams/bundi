package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.material.*;
import com.branwilliams.bundi.engine.shader.Environment;
import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.bundi.engine.shader.modular.features.BillboardFeature;
import com.branwilliams.bundi.engine.shader.modular.features.FogFeature;
import com.branwilliams.bundi.engine.shader.modular.features.LightingFeature;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.GL_TRUE;

/**
 * Compiles and links every combination of the built-in vertex formats, material formats, shading models, features
 * and output targets in a hidden window, so GLSL errors show up as test failures instead of at runtime. Skipped when
 * no OpenGL context can be created (e.g. on a headless machine).
 */
public class ModularShaderCompileTest {

    private static long window;

    @BeforeAll
    public static void createContext() {
        assumeTrue(glfwInit(), "GLFW could not be initialized");
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        // The same context the engine's Window creates.
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GL_TRUE);
        window = glfwCreateWindow(64, 64, "shader compile test", 0, 0);
        if (window == 0) {
            glfwTerminate();
        }
        assumeTrue(window != 0, "No OpenGL context available");
        glfwMakeContextCurrent(window);
        GL.createCapabilities();
    }

    @AfterAll
    public static void destroyContext() {
        if (window != 0) {
            glfwDestroyWindow(window);
            GLFW.glfwTerminate();
        }
    }

    private static Map<String, MaterialFormat> materialFormats() {
        SurfaceInput<Float> wetness = SurfaceInput.custom("wetness", GlslType.FLOAT, "0.0", ColorSpace.LINEAR);
        Map<String, MaterialFormat> formats = new LinkedHashMap<>();
        formats.put("empty", MaterialFormat.EMPTY);
        formats.put("constants", MaterialFormat.builder().constant(SurfaceInputs.BASE_COLOR)
                .constant(SurfaceInputs.SPECULAR).constant(SurfaceInputs.ROUGHNESS)
                .constant(SurfaceInputs.METALLIC).constant(SurfaceInputs.EMISSIVE).build());
        formats.put("baseColor", MaterialFormat.builder().texture(SurfaceInputs.BASE_COLOR).build());
        formats.put("baseColorNormal", MaterialFormat.builder().texture(SurfaceInputs.BASE_COLOR)
                .texture(SurfaceInputs.NORMAL).build());
        formats.put("baseColorSpecularEmissive", MaterialFormat.builder().texture(SurfaceInputs.BASE_COLOR)
                .texture(SurfaceInputs.SPECULAR).texture(SurfaceInputs.EMISSIVE).build());
        formats.put("packedPbr", MaterialFormat.builder()
                .texture(SurfaceInputs.BASE_COLOR, "albedoMetal", "rgb")
                .texture(SurfaceInputs.METALLIC, "albedoMetal", "a")
                .texture(SurfaceInputs.NORMAL, "normalRough", "rgb")
                .texture(SurfaceInputs.ROUGHNESS, "normalRough", "a").build());
        formats.put("srgbPacked", MaterialFormat.builder()
                .slot("albedoData", true)
                .texture(SurfaceInputs.BASE_COLOR, "albedoData", "rgb")
                .texture(SurfaceInputs.ROUGHNESS, "albedoData", "a")
                .texture(SurfaceInputs.AO, "albedoData", "g")
                .texture(SurfaceInputs.METALLIC, "albedoData", "b")
                .texture(SurfaceInputs.EMISSIVE, true).build());
        formats.put("triplanar", MaterialFormat.builder().texture(SurfaceInputs.BASE_COLOR)
                .texture(SurfaceInputs.NORMAL).texture(SurfaceInputs.EMISSIVE).constant(SurfaceInputs.ROUGHNESS)
                .mapping(TextureMapping.TRIPLANAR).build());
        formats.put("vertexColor", MaterialFormat.builder()
                .vertexAttribute(SurfaceInputs.BASE_COLOR, VertexElements.COLOR, "rgba").build());
        formats.put("custom", MaterialFormat.builder().texture(SurfaceInputs.BASE_COLOR).constant(wetness).build());
        return formats;
    }

    private static boolean needsUv(MaterialFormat format) {
        if (format.getMapping() == TextureMapping.TRIPLANAR) {
            return false;
        }
        for (InputSource source : format.getSources().values()) {
            if (source instanceof InputSource.TextureChannel) {
                return true;
            }
        }
        return false;
    }

    private static boolean needsColor(MaterialFormat format) {
        for (InputSource source : format.getSources().values()) {
            if (source instanceof InputSource.VertexAttribute attribute
                    && attribute.element() == VertexElements.COLOR) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void testEveryCombinationCompiles() {
        Environment environment = new Environment(null, null, null, null);
        List<VertexFormat<?>> vertexFormats = Arrays.asList(VertexFormat.POSITION_NORMAL,
                VertexFormat.POSITION_UV_NORMAL, VertexFormat.POSITION_UV_NORMAL_TANGENT,
                VertexFormat.POSITION_NORMAL_COLOR, VertexFormat.POSITION_2D_UV, VertexFormat.POSITION_UV);
        List<ShadingModel> models = Arrays.asList(ShadingModels.UNLIT, ShadingModels.BLINN_PHONG, ShadingModels.PBR);
        Map<OutputTarget, List<ShaderFeature>> featureSets = new LinkedHashMap<>();
        featureSets.put(OutputTarget.DIRECT, Arrays.asList(new LightingFeature(() -> environment),
                new FogFeature(() -> environment)));
        featureSets.put(OutputTarget.HDR, Arrays.asList(new LightingFeature(() -> environment, 1, 1),
                new FogFeature(() -> environment)));
        featureSets.put(OutputTarget.LDR_TONEMAPPED, Arrays.asList(new BillboardFeature(),
                new LightingFeature(() -> environment)));

        List<String> failures = new ArrayList<>();
        int compiled = 0;
        for (VertexFormat<?> vertexFormat : vertexFormats) {
            for (Map.Entry<String, MaterialFormat> material : materialFormats().entrySet()) {
                boolean composable = !(needsUv(material.getValue()) && !vertexFormat.hasElement(VertexElements.UV))
                        && !(needsColor(material.getValue()) && !vertexFormat.hasElement(VertexElements.COLOR));
                for (ShadingModel model : models) {
                    for (Map.Entry<OutputTarget, List<ShaderFeature>> features : featureSets.entrySet()) {
                        String name = vertexFormat + " / " + material.getKey() + " / " + model.id() + " / "
                                + features.getKey();
                        try {
                            ModularShaderProgram program = new ModularShaderProgram(vertexFormat,
                                    material.getValue(), model, features.getValue(), features.getKey());
                            program.destroy();
                            compiled++;
                            if (!composable) {
                                failures.add(name + ": expected a composition error");
                            }
                        } catch (ShaderCompositionException e) {
                            if (composable) {
                                failures.add(name + ": " + e.getMessage());
                            }
                        } catch (Throwable e) {
                            // Shader exceptions extend Throwable.
                            failures.add(name + ": " + e.getMessage());
                        }
                    }
                }
            }
        }
        assertTrue(failures.isEmpty(), () -> failures.size() + " failures:\n" + String.join("\n", failures));
        int variants = compiled;
        assertTrue(variants > 300, () -> "only " + variants + " variants compiled");
        System.out.println("Compiled and linked " + variants + " shader variants");
    }
}
