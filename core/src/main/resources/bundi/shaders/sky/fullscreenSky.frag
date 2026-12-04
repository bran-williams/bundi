// Prepended at load time with bundi/shaders/lib/color.glsl.

in vec3 passDirection;

out vec4 fragColor;

uniform samplerCube cubeMap;

// Scales the sky's radiance.
uniform float intensity;

// 0 = none, 1 = decode sRGB to linear (plain cube map, linear target),
// 2 = encode linear to sRGB (sRGB cube map, gamma-space target).
uniform int colorConversion;

void main() {
    vec3 color = texture(cubeMap, normalize(passDirection)).rgb;
    if (colorConversion == 1) {
        color = srgbToLinear(color);
    } else if (colorConversion == 2) {
        color = linearToSrgb(color);
    }
    fragColor = vec4(color * intensity, 1.0);
}
