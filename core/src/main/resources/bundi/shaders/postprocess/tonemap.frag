// Tonemaps linear HDR radiance and encodes it as sRGB for display.
// Prepended at load time with bundi/shaders/lib/color.glsl and bundi/shaders/lib/tonemap.glsl.

in vec2 textureCoordinates;

out vec4 fragColor;

uniform sampler2D sceneTexture;
uniform float exposure;
// 0 = exponential, 1 = Reinhard, 2 = ACES
uniform int toneMapOperator;

void main() {
    vec3 hdr = texture(sceneTexture, textureCoordinates).rgb;

    vec3 mapped;
    if (toneMapOperator == 1) {
        mapped = tonemapReinhard(hdr, exposure);
    } else if (toneMapOperator == 2) {
        mapped = tonemapAces(hdr, exposure);
    } else {
        mapped = tonemapExponential(hdr, exposure);
    }

    fragColor = vec4(linearToSrgb(mapped), 1.0);
}
