package com.branwilliams.bundi.engine.shader.modular;

import java.util.Map;
import java.util.Set;

/**
 * The output of {@link ShaderComposer}: GLSL source for each stage plus everything needed to set the program up.
 *
 * @param vertexSource The vertex shader source.
 * @param fragmentSource The fragment shader source.
 * @param uniforms The names of every uniform the program may set.
 * @param samplerUnits Sampler uniforms mapped to the texture unit they read from.
 * @param tessControlSource The tessellation control shader source, or null if the program is not tessellated.
 * @param tessEvaluationSource The tessellation evaluation shader source, or null if the program is not tessellated.
 */
public record ComposedShader(String vertexSource, String fragmentSource, Set<String> uniforms,
                             Map<String, Integer> samplerUnits, String tessControlSource,
                             String tessEvaluationSource) {

    public ComposedShader(String vertexSource, String fragmentSource, Set<String> uniforms,
                          Map<String, Integer> samplerUnits) {
        this(vertexSource, fragmentSource, uniforms, samplerUnits, null, null);
    }

    /**
     * @return True if the program has tessellation stages and draws patches.
     * */
    public boolean isTessellated() {
        return tessControlSource != null;
    }

    /**
     * @return The source with line numbers, for matching compiler errors to lines.
     * */
    public static String withLineNumbers(String source) {
        String[] lines = source.split("\n", -1);
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            builder.append(String.format("%4d: %s%n", i + 1, lines[i]));
        }
        return builder.toString();
    }
}
