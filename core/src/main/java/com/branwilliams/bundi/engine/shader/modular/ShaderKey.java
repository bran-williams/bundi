package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.material.MaterialFormat;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;

import java.util.ArrayList;
import java.util.List;

/**
 * Identifies one composed shader variant. Two keys are equal exactly when they would generate the same GLSL.
 */
public record ShaderKey(VertexFormat<?> vertexFormat, MaterialFormat materialFormat, String shadingModelId,
                        List<String> featureKeys, OutputTarget outputTarget) {

    public static ShaderKey of(VertexFormat<?> vertexFormat, MaterialFormat materialFormat,
                               ShadingModel shadingModel, List<? extends ShaderFeature> features,
                               OutputTarget outputTarget) {
        List<String> featureKeys = new ArrayList<>(features.size());
        for (ShaderFeature feature : features) {
            featureKeys.add(feature.key());
        }
        return new ShaderKey(vertexFormat, materialFormat, shadingModel.id(), List.copyOf(featureKeys),
                outputTarget);
    }
}
