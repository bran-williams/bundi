// Iterates the scene's lights and shades each with the shading model's shadeLight function.
// Requires MAX_DIR_LIGHTS and MAX_POINT_LIGHTS to be defined.

struct DirectionalLight {
    vec3 direction;  // direction the light travels
    vec3 radiance;   // color * intensity
};

struct PointLight {
    vec3 position;
    vec3 radiance;   // color * intensity
    float constant;
    float linear;
    float quadratic;
};

uniform DirectionalLight dirLights[MAX_DIR_LIGHTS];
uniform int dirLightCount;

uniform PointLight pointLights[MAX_POINT_LIGHTS];
uniform int pointLightCount;

uniform vec3 ambientColor;

vec3 shadeDirectionalLights(Surface surface, vec3 viewDir) {
    vec3 result = vec3(0.0);
    for (int i = 0; i < MAX_DIR_LIGHTS; i++) {
        if (i >= dirLightCount) {
            break;
        }
        LightSample light;
        light.direction = normalize(-dirLights[i].direction);
        light.radiance = dirLights[i].radiance;
        result += shadeLight(surface, light, viewDir);
    }
    // Set by features that know a surface can't see the sky, e.g. from baked sky light; 1.0 by default.
    return result * surface.directVisibility;
}

vec3 shadePointLights(Surface surface, vec3 viewDir) {
    vec3 result = vec3(0.0);
    for (int i = 0; i < MAX_POINT_LIGHTS; i++) {
        if (i >= pointLightCount) {
            break;
        }
        vec3 toLight = pointLights[i].position - surface.position;
        float distance = length(toLight);
        float attenuation = 1.0 / (pointLights[i].constant + pointLights[i].linear * distance
                + pointLights[i].quadratic * distance * distance);

        LightSample light;
        light.direction = toLight / max(distance, 1e-5);
        light.radiance = pointLights[i].radiance * attenuation;
        result += shadeLight(surface, light, viewDir);
    }
    return result;
}
