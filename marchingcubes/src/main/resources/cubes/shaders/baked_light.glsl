// Baked light levels (see BakedLightFeature). A light vector holds sky, red, green and blue levels, each 0..1.
// Needs BAKED_LIGHT_FALLOFF and the bakedLight_* uniforms.

// Brightness of a light level: 1.0 at full strength, dropping by BAKED_LIGHT_FALLOFF per level, 0.0 when unlit.
float bakedLightCurve(float level) {
    return level <= 0.0 ? 0.0 : pow(BAKED_LIGHT_FALLOFF, 15.0 * (1.0 - level));
}

// Ambient irradiance from baked light: sky light tinted by the sky color, plus colored block light, plus a small
// floor so the deepest caves aren't pure black. With baked light switched off, the plain sky color everywhere.
vec3 bakedLightIrradiance(vec4 light) {
    vec3 sky = bakedLight_skyColor * bakedLightCurve(light.x) * bakedLight_skyScale;
    vec3 block = bakedLight_blockColor
            * vec3(bakedLightCurve(light.y), bakedLightCurve(light.z), bakedLightCurve(light.w));
    vec3 baked = sky + block + bakedLight_minimumAmbient;
    return mix(bakedLight_skyColor, baked, bakedLight_enabled);
}

// How much of the sun reaches the surface: all of it under open sky, none deep inside caves.
float bakedLightSunVisibility(vec4 light) {
    return mix(1.0, smoothstep(BAKED_LIGHT_SKY_LO, 1.0, light.x), bakedLight_enabled);
}

// The light itself as a color, for the debug view: block light as its own color, sky light as blue.
vec3 bakedLightDebugColor(vec4 light) {
    return light.yzw + vec3(0.3, 0.5, 1.0) * light.x * 0.5;
}
