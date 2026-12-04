// Physically based shading: Cook-Torrance microfacet specular (GGX distribution, Smith-Schlick geometry, Schlick
// Fresnel) with a Lambertian diffuse term, metallic-roughness workflow.
// Reads surface.baseColor, surface.metallic, surface.roughness and surface.ao.

const float PBR_PI = 3.14159265359;

float distributionGGX(vec3 N, vec3 H, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float nDotH = max(dot(N, H), 0.0);
    float denom = nDotH * nDotH * (a2 - 1.0) + 1.0;
    return a2 / (PBR_PI * denom * denom);
}

float geometrySchlickGGX(float nDotV, float roughness) {
    float r = roughness + 1.0;
    float k = (r * r) / 8.0;
    return nDotV / (nDotV * (1.0 - k) + k);
}

float geometrySmith(vec3 N, vec3 V, vec3 L, float roughness) {
    return geometrySchlickGGX(max(dot(N, V), 0.0), roughness) * geometrySchlickGGX(max(dot(N, L), 0.0), roughness);
}

vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

// Cook-Torrance BRDF for one light, multiplied by the light's radiance and the cosine term. Shared by the forward
// modular shaders and the deferred PBR light pass.
vec3 shadePbr(vec3 N, vec3 V, vec3 L, vec3 radiance, vec3 albedo, float metallic, float roughness) {
    vec3 H = normalize(V + L);
    metallic = clamp(metallic, 0.0, 1.0);
    // Very low roughness turns point lights into invisible pin pricks.
    roughness = clamp(roughness, 0.04, 1.0);

    vec3 F0 = mix(vec3(0.04), albedo, metallic);
    float NDF = distributionGGX(N, H, roughness);
    float G = geometrySmith(N, V, L, roughness);
    vec3 F = fresnelSchlick(max(dot(H, V), 0.0), F0);

    float nDotL = max(dot(N, L), 0.0);
    vec3 specular = (NDF * G * F) / max(4.0 * max(dot(N, V), 0.0) * nDotL, 0.001);

    // Energy conservation: what is not reflected is diffused, and metals do not diffuse.
    vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);

    return (kD * albedo / PBR_PI + specular) * radiance * nDotL;
}

#ifndef PBR_BRDF_ONLY
vec3 shadeLight(Surface surface, LightSample light, vec3 viewDir) {
    return shadePbr(surface.normal, viewDir, light.direction, light.radiance, surface.baseColor.rgb,
            surface.metallic, surface.roughness);
}

vec3 shadeAmbient(Surface surface, vec3 viewDir, vec3 ambient) {
    return ambient * surface.baseColor.rgb * surface.ao;
}
#endif
