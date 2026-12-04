#version 330 core

// Grass, shaded into the HDR buffer (linear radiance) to match the terrain: the sun (kept out of caves by baked sky
// light), the player's light, baked ambient light and fog. Blades are thin, so light also comes through them from
// behind.
//
// The color is the grass type's, from root to tip, with the root taking the ground's color; the model's vertex
// colors and texture can tint or replace it (see GrassType). Textured models with alpha-masked materials discard the
// fragments outside the mask.

in vec3 vWorldPos;
in vec3 vNormal;
in vec3 vGroundNormal;
in vec4 vLight;
in float vHeight;
in float vVariation;
in float vViewDepth;
in float vFar;
in vec2 vUv;
in vec4 vColor;
in vec3 vGroundColor;

out vec4 fragColor;

uniform vec3 cameraPosition;
uniform vec3 sunDirection;            // the way the sun's light travels
uniform vec3 sunRadiance;
uniform vec3 pointLightPosition;
uniform vec3 pointLightRadiance;
uniform vec3 pointLightAttenuation;   // constant, linear, quadratic
uniform vec3 fogColor;                // linear
uniform float fogDensity;

// The kind of grass being drawn (GrassType); colors are linear.
uniform vec3 rootColor;
uniform vec3 bodyColor;
uniform vec3 tipColor;
uniform vec3 dryColor;
uniform float dryness;
uniform float groundColorAmount;
uniform float modelColorAmount;
uniform float textureColorAmount;
uniform sampler2D grassTexture;
uniform float textured;
uniform float alphaCutoff;

uniform vec3 bakedLight_skyColor;
uniform float bakedLight_skyScale;
uniform vec3 bakedLight_blockColor;
uniform vec3 bakedLight_minimumAmbient;
uniform float bakedLight_enabled;
uniform float bakedLight_debug;

#define BAKED_LIGHT_FALLOFF 0.8
#define BAKED_LIGHT_SKY_LO 0.35
#include "cubes/shaders/baked_light.glsl"
#include "cubes/shaders/grass_common.glsl"

const float PI = 3.14159265;

void main() {
    vec4 texel = vec4(1.0);
    if (textured > 0.5) {
        texel = texture(grassTexture, vUv);
        // Mipmaps average thin blades into the background, below the cutoff, so distant cards would thin away:
        // scale alpha up with the mip level sampled to keep them about as covered as up close.
        vec2 texels = vUv * vec2(textureSize(grassTexture, 0));
        vec2 dx = dFdx(texels), dy = dFdy(texels);
        float mip = max(0.0, 0.5 * log2(max(dot(dx, dx), dot(dy, dy))));
        texel.a *= 1.0 + mip * 0.25;
        if (texel.a < alphaCutoff) {
            discard;
        }
    }

    vec3 V = normalize(cameraPosition - vWorldPos);
    vec3 N = normalize(vNormal);
    // Grass is two-sided: shade the side facing the camera.
    if (dot(N, V) < 0.0) {
        N = -N;
    }

    // Root to tip, the root growing out of the ground's color.
    vec3 root = mix(rootColor, vGroundColor, groundColorAmount);
    vec3 body = mix(bodyColor, tipColor, smoothstep(0.25, 1.0, vHeight));
    vec3 albedo = mix(root, body, smoothstep(0.0, 0.4, vHeight));
    // Field-scale variation (drier patches) and each blade a shade of its own.
    float dry = smoothstep(0.45, 0.85, grassNoise(vWorldPos.xz * 0.035 + 3.7)) * dryness;
    albedo = mix(albedo, dryColor * mix(0.6, 1.0, vHeight), dry * (0.4 + 0.6 * vVariation));
    albedo *= 0.82 + 0.36 * vVariation;
    albedo = mix(albedo, albedo * vColor.rgb, modelColorAmount);
    albedo = mix(albedo, texel.rgb * (0.82 + 0.36 * vVariation), textureColorAmount * textured);

    // Roots sit in the shade of the blades around them. Far away a blade is a pixel or two, and its shaded root would
    // read as a dark speck: fade the effect out.
    float occlusion = mix(mix(0.35, 1.0, smoothstep(0.0, 0.8, vHeight)), 1.0, vFar * 0.7);

    vec3 L = normalize(-sunDirection);
    float sunVisibility = bakedLightSunVisibility(vLight);
    float nDotL = dot(N, L);
    // Wrapped diffuse, partly the ground's response: a field of grass is more a volume than a surface.
    float diffuse = mix(max(nDotL * 0.6 + 0.4, 0.0), max(dot(vGroundNormal, L), 0.0), 0.35);
    // Light through the blade from behind, strongest looking toward the sun.
    float through = max(-nDotL, 0.0) * 0.35 + pow(max(dot(-V, L), 0.0), 8.0) * 0.6;
    vec3 translucency = albedo * vec3(1.0, 1.15, 0.55) * through * smoothstep(0.1, 1.0, vHeight);
    vec3 H = normalize(L + V);
    float specular = pow(max(dot(N, H), 0.0), 40.0) * 0.08 * vHeight;
    vec3 direct = sunRadiance * sunVisibility * ((albedo * diffuse + translucency) / PI + specular);
    direct *= mix(0.45, 1.0, occlusion);

    vec3 toLight = pointLightPosition - vWorldPos;
    float lightDistance = length(toLight);
    float attenuation = 1.0 / (pointLightAttenuation.x + pointLightAttenuation.y * lightDistance
            + pointLightAttenuation.z * lightDistance * lightDistance);
    float pointDiffuse = max(dot(N, toLight / max(lightDistance, 1e-4)) * 0.6 + 0.4, 0.0);
    vec3 point = pointLightRadiance * attenuation * albedo / PI * pointDiffuse * occlusion;

    vec3 ambient = bakedLightIrradiance(vLight) * albedo * occlusion;

    vec3 color = ambient + direct + point;
    color = mix(color, fogColor, clamp(1.0 - exp(-vViewDepth * fogDensity), 0.0, 1.0));
    if (bakedLight_debug > 0.5) {
        color = bakedLightDebugColor(vLight);
    }
    fragColor = vec4(color, 1.0);
}
