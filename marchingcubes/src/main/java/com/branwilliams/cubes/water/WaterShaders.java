package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.shader.ShaderInitializationException;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.ShaderUniformException;
import com.branwilliams.bundi.engine.util.IOUtils;
import org.joml.Vector3f;

/**
 * Builds the water's shader programs from the marchingcubes resources, and holds the water's look.
 */
public final class WaterShaders {

    /** Light absorbed per world unit of water, per channel: red goes first, then green. */
    public static final Vector3f ABSORPTION = new Vector3f(0.40F, 0.085F, 0.055F);

    /** The color deep water takes on, relative to the light around it. */
    public static final Vector3f SCATTER_COLOR = new Vector3f(0.035F, 0.16F, 0.20F);

    public static final String[] SURFACE_UNIFORMS = {
            "projectionMatrix", "viewMatrix", "modelMatrix",
            "sceneColor", "sceneDepth", "waterNormals", "screenSize", "nearPlane", "farPlane",
            "cameraPosition", "time", "sunDirection", "sunRadiance", "skyRadiance", "fogDensity",
            "absorption", "scatterColor", "bakedLightEnabled", "underwater", "ripples", "rippleStrength",
            "cameraForward", "wakeTexture", "wakeArea", "wakeEnabled"
    };

    public static final String[] UNDERWATER_UNIFORMS = {
            "sceneColor", "sceneDepth", "nearPlane", "farPlane", "time", "absorption", "scatter",
            "inverseProjection", "inverseView", "surfaceHeight"
    };

    public static final String[] SPRAY_UNIFORMS = {
            "projectionMatrix", "viewMatrix", "pixelsPerUnit", "light"
    };

    private WaterShaders() {}

    /**
     * @return The spray program (spray.vert, spray.frag).
     * */
    public static ShaderProgram spray() throws ShaderInitializationException, ShaderUniformException {
        return program("cubes/shaders/spray.vert", "cubes/shaders/spray.frag", SPRAY_UNIFORMS);
    }

    /**
     * @return The water surface program (water.vert, water.frag), shaded but not displaced.
     * */
    public static ShaderProgram surface() throws ShaderInitializationException, ShaderUniformException {
        return program("cubes/shaders/water.vert", "cubes/shaders/water.frag", SURFACE_UNIFORMS);
    }

    /**
     * @return The water surface program, subdivided near the camera and displaced by the waves and the player's wake
     * (adds water.tesc, water.tese). Needs OpenGL 4.0; it draws patches of 3 vertices.
     * */
    public static ShaderProgram displacedSurface() throws ShaderInitializationException, ShaderUniformException {
        ShaderProgram program = new ShaderProgram();
        program.setVertexShader(require("cubes/shaders/water.vert"));
        program.setTessellationControlShader(require("cubes/shaders/water.tesc"));
        program.setTessellationEvaluationShader(require("cubes/shaders/water.tese"));
        program.setFragmentShader(require("cubes/shaders/water.frag"));
        program.link();
        createUniforms(program, SURFACE_UNIFORMS);
        return program;
    }

    /**
     * @return The underwater view program (a full-screen pass).
     * */
    public static ShaderProgram underwater() throws ShaderInitializationException, ShaderUniformException {
        return program("bundi/shaders/postprocess/fullscreen.vert", "cubes/shaders/underwater.frag",
                UNDERWATER_UNIFORMS);
    }

    private static ShaderProgram program(String vertex, String fragment, String[] uniforms)
            throws ShaderInitializationException, ShaderUniformException {
        ShaderProgram program = new ShaderProgram();
        program.setVertexShader(require(vertex));
        program.setFragmentShader(require(fragment));
        program.link();
        createUniforms(program, uniforms);
        return program;
    }

    private static void createUniforms(ShaderProgram program, String[] uniforms) throws ShaderUniformException {
        for (String uniform : uniforms) {
            // Not required: the compiler may drop a uniform a variant doesn't use.
            program.createUniform(uniform, false);
        }
    }

    /**
     * @return A shader's source, with each {@code #include "resource"} line replaced by that resource's source.
     * */
    public static String require(String resource) throws ShaderInitializationException {
        String source = IOUtils.readResource(resource, null);
        if (source == null) {
            throw new ShaderInitializationException("Missing shader resource " + resource);
        }
        StringBuilder expanded = new StringBuilder();
        for (String line : source.split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#include \"") && trimmed.endsWith("\"")) {
                String included = trimmed.substring("#include \"".length(), trimmed.length() - 1);
                if (included.equals(resource)) {
                    throw new ShaderInitializationException(resource + " includes itself");
                }
                expanded.append(require(included)).append('\n');
            } else {
                expanded.append(line).append('\n');
            }
        }
        return expanded.toString();
    }
}
