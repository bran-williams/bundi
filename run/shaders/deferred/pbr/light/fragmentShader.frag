// Deferred PBR light pass.
// PbrLightShaderProgram prepends "#version 330 core", "#define PBR_BRDF_ONLY" and bundi/shaders/lib/brdf_pbr.glsl,
// which provides shadePbr: the same BRDF the forward modular shaders use.

in vec2 textureCoordinates;

out vec4 fragColor;

const int MAX_LIGHTS = 16;

uniform sampler2D albedoTexture;
uniform sampler2D normalTexture;
uniform sampler2D depthTexture;

uniform mat4 projectionMatrix;
uniform mat4 viewMatrix;

uniform vec3 cameraPosition;
uniform int numLights;

uniform struct Light {
    vec3 position;
    vec3 color;

    // variables for attenuation
    float constant;
    float linear;
    float quadratic;
} lights[MAX_LIGHTS];

/*
    Calculates the world-space position from the depth value.
    Credits to: https://stackoverflow.com/a/32246825 for this function.
*/
vec3 worldPosFromDepth(float depth) {
    float z = depth * 2.0 - 1.0;

    vec4 clipSpacePosition = vec4(textureCoordinates * 2.0 - 1.0, z, 1.0);
    vec4 viewSpacePosition = inverse(projectionMatrix) * clipSpacePosition;

    // Perspective division
    viewSpacePosition /= viewSpacePosition.w;

    vec4 worldSpacePosition = inverse(viewMatrix) * viewSpacePosition;

    return worldSpacePosition.xyz;
}

vec3 calculateLight(Light light, vec3 position, vec3 albedo, float metallic, vec3 N, float roughness) {
    vec3 V = normalize(cameraPosition - position);
    vec3 L = normalize(light.position - position);
    float distance = length(light.position - position);
    float attenuation = 1.0 / (light.constant + light.linear * distance + light.quadratic * (distance * distance));
    return shadePbr(N, V, L, light.color * attenuation, albedo, metallic, roughness);
}

void main() {
    float depth = texture(depthTexture, textureCoordinates).r;

    // Nothing was rendered here (the depth buffer is cleared to 1.0). Leave it for the skybox pass instead of lighting
    // an empty gbuffer texel, whose zero-length normal would produce undefined results.
    if (depth >= 1.0) {
        discard;
    }

    vec3 position = worldPosFromDepth(depth);

    // Albedo and metallic are stored in the albedo texture.
    vec4 colorSample = texture(albedoTexture, textureCoordinates);
    vec3 albedo = pow(colorSample.rgb, vec3(2.2));
    float metallic = colorSample.a;

    // Normal vector and roughness are stored in the normal texture.
    vec4 normalSample = texture(normalTexture, textureCoordinates);
    vec3 normal = normalSample.rgb;
    float roughness = normalSample.a;

    vec3 Lo = vec3(0);
    for (int i = 0; i < numLights; i++) {
        Lo += calculateLight(lights[i], position, albedo, metallic, normal, roughness);
    }

    vec3 ambient = vec3(0.03) * albedo; // * ao;
    vec3 color = ambient + Lo;

    // Output linear HDR radiance. Tonemapping and gamma correction are applied once, in the tone mapping pass.
    fragColor = vec4(color, 1.0);
}
