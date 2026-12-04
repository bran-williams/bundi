// Exponential distance fog.

vec3 applyFog(vec3 color, float distance, vec3 fogColor, float fogDensity) {
    float fogAmount = 1.0 - exp(-distance * fogDensity);
    return mix(color, fogColor, clamp(fogAmount, 0.0, 1.0));
}
