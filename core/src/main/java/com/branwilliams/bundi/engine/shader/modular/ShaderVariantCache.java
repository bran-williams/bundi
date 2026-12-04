package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.core.Destructible;
import com.branwilliams.bundi.engine.material.MaterialFormat;
import com.branwilliams.bundi.engine.shader.ShaderInitializationException;
import com.branwilliams.bundi.engine.shader.ShaderUniformException;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Compiles each shader variant once and keeps it until destroyed. A variant that fails to compose or compile is
 * logged once and skipped from then on, instead of failing every frame.
 */
public class ShaderVariantCache implements Destructible {

    private static final Logger log = LoggerFactory.getLogger(ShaderVariantCache.class);

    private final Map<ShaderKey, ModularShaderProgram> programs = new HashMap<>();

    private final Set<ShaderKey> failed = new HashSet<>();

    /**
     * @return The program for the combination, compiling it on first use, or null if it cannot be built.
     * */
    public ModularShaderProgram get(VertexFormat<?> vertexFormat, MaterialFormat materialFormat,
                                    ShadingModel shadingModel, List<? extends ShaderFeature> features,
                                    OutputTarget outputTarget) {
        ShaderKey key = ShaderKey.of(vertexFormat, materialFormat, shadingModel, features, outputTarget);
        ModularShaderProgram program = programs.get(key);
        if (program != null || failed.contains(key)) {
            return program;
        }

        try {
            program = new ModularShaderProgram(vertexFormat, materialFormat, shadingModel, features, outputTarget);
            programs.put(key, program);
            log.debug("Compiled shader variant {}", key);
            return program;
        } catch (ShaderInitializationException | ShaderUniformException | ShaderCompositionException e) {
            failed.add(key);
            log.error("Unable to build shader variant {}: {}", key, e.getMessage());
            return null;
        }
    }

    /**
     * @return The number of compiled variants.
     * */
    public int size() {
        return programs.size();
    }

    @Override
    public void destroy() {
        programs.values().forEach(ModularShaderProgram::destroy);
        programs.clear();
        failed.clear();
    }
}
