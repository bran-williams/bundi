// Perturbs a surface normal with a tangent-space normal map sample (already unpacked to the -1 to 1 range).

// Uses the mesh's tangent. The bitangent handedness matches the engine's meshes.
vec3 applyNormalMap(vec3 normal, vec3 tangent, vec3 tangentNormal) {
    tangent = normalize(tangent - dot(tangent, normal) * normal);
    vec3 bitangent = cross(tangent, normal);
    return normalize(mat3(tangent, bitangent, normal) * tangentNormal);
}

// Builds the tangent frame from screen-space derivatives, so meshes without tangents can be normal mapped.
// Christian Schueler, "Normal Mapping Without Precomputed Tangents".
vec3 applyNormalMapDerivatives(vec3 normal, vec3 position, vec2 uv, vec3 tangentNormal) {
    vec3 dp1 = dFdx(position);
    vec3 dp2 = dFdy(position);
    vec2 duv1 = dFdx(uv);
    vec2 duv2 = dFdy(uv);

    vec3 dp2perp = cross(dp2, normal);
    vec3 dp1perp = cross(normal, dp1);
    vec3 tangent = dp2perp * duv1.x + dp1perp * duv2.x;
    vec3 bitangent = dp2perp * duv1.y + dp1perp * duv2.y;

    float invMax = inversesqrt(max(max(dot(tangent, tangent), dot(bitangent, bitangent)), 1e-12));
    return normalize(mat3(tangent * invMax, bitangent * invMax, normal) * tangentNormal);
}
