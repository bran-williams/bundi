// Maps linear HDR radiance into the 0 to 1 range.

vec3 tonemapExponential(vec3 color, float exposure) {
    return vec3(1.0) - exp(-color * exposure);
}

vec3 tonemapReinhard(vec3 color, float exposure) {
    color *= exposure;
    return color / (color + vec3(1.0));
}

// Krzysztof Narkowicz's fit of the ACES filmic curve.
vec3 tonemapAces(vec3 color, float exposure) {
    color *= exposure;
    return clamp((color * (2.51 * color + 0.03)) / (color * (2.43 * color + 0.59) + 0.14), 0.0, 1.0);
}
