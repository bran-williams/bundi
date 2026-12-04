// Conversions between sRGB-encoded colors and linear values. vec4 overloads leave alpha unchanged, matching how
// sRGB textures store alpha linearly.

float srgbToLinear(float value) {
    return pow(max(value, 0.0), 2.2);
}

vec2 srgbToLinear(vec2 color) {
    return pow(max(color, vec2(0.0)), vec2(2.2));
}

vec3 srgbToLinear(vec3 color) {
    return pow(max(color, vec3(0.0)), vec3(2.2));
}

vec4 srgbToLinear(vec4 color) {
    return vec4(srgbToLinear(color.rgb), color.a);
}

float linearToSrgb(float value) {
    return pow(max(value, 0.0), 1.0 / 2.2);
}

vec2 linearToSrgb(vec2 color) {
    return pow(max(color, vec2(0.0)), vec2(1.0 / 2.2));
}

vec3 linearToSrgb(vec3 color) {
    return pow(max(color, vec3(0.0)), vec3(1.0 / 2.2));
}

vec4 linearToSrgb(vec4 color) {
    return vec4(linearToSrgb(color.rgb), color.a);
}
