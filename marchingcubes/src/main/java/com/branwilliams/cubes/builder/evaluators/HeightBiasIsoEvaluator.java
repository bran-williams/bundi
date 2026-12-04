package com.branwilliams.cubes.builder.evaluators;

/**
 * Biases a field towards solid below a base height and empty above it. Chained after a noise evaluator, this turns a
 * volume full of caves into terrain with a ground surface, overhangs and caves near it.
 */
public class HeightBiasIsoEvaluator implements IsoEvaluator {

    private final float baseHeight;

    private final float falloff;

    /**
     * @param baseHeight The height around which the surface forms.
     * @param falloff How far above or below the base height the bias changes the value by 1. Larger values give
     *                taller features.
     * */
    public HeightBiasIsoEvaluator(float baseHeight, float falloff) {
        this.baseHeight = baseHeight;
        this.falloff = falloff;
    }

    @Override
    public float evaluate(float x, float y, float z, float isoValue) {
        return isoValue + (baseHeight - y) / falloff;
    }
}
