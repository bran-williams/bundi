// Blinn-Phong shading model.
// Reads surface.baseColor, surface.specular, surface.shininess and surface.ao.

vec3 shadeLight(Surface surface, LightSample light, vec3 viewDir) {
    float nDotL = max(dot(surface.normal, light.direction), 0.0);
    vec3 diffuse = surface.baseColor.rgb * nDotL;

    vec3 specular = vec3(0.0);
    if (nDotL > 0.0) {
        vec3 halfwayDir = normalize(light.direction + viewDir);
        specular = surface.specular * pow(max(dot(surface.normal, halfwayDir), 0.0), surface.shininess);
    }
    return (diffuse + specular) * light.radiance;
}

vec3 shadeAmbient(Surface surface, vec3 viewDir, vec3 ambient) {
    return ambient * surface.baseColor.rgb * surface.ao;
}
