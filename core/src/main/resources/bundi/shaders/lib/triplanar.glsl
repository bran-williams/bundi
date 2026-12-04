// World-space triplanar texture projection.
// Normal blending follows Ben Golus, "Normal Mapping for a Triplanar Shader" (whiteout blend with UV flipping).

struct TriplanarCoords {
    vec2 uvX;       // projection along the X axis (side)
    vec2 uvY;       // projection along the Y axis (top)
    vec2 uvZ;       // projection along the Z axis (front)
    vec3 weights;   // blend weight of each projection, summing to 1
    vec3 axisSign;  // -1 or 1 per axis, the facing of the surface
};

TriplanarCoords computeTriplanar(vec3 position, vec3 normal, float tile, float sharpness) {
    TriplanarCoords t;
    t.axisSign = vec3(normal.x < 0.0 ? -1.0 : 1.0, normal.y < 0.0 ? -1.0 : 1.0, normal.z < 0.0 ? -1.0 : 1.0);

    t.uvX = position.zy * tile;
    t.uvY = position.xz * tile;
    t.uvZ = position.xy * tile;

    // Mirror the projections on the negative sides so textures are not reversed.
    t.uvX.x *= t.axisSign.x;
    t.uvY.x *= t.axisSign.y;
    t.uvZ.x *= -t.axisSign.z;

    vec3 weights = pow(abs(normal), vec3(sharpness));
    t.weights = weights / max(weights.x + weights.y + weights.z, 1e-5);
    return t;
}

vec4 sampleTriplanar(sampler2D textureSampler, TriplanarCoords t) {
    return texture(textureSampler, t.uvX) * t.weights.x
         + texture(textureSampler, t.uvY) * t.weights.y
         + texture(textureSampler, t.uvZ) * t.weights.z;
}

// Samples a tangent-space normal map (0 to 1 encoding) with each projection and returns the world-space normal.
vec3 sampleTriplanarNormal(sampler2D normalSampler, TriplanarCoords t, vec3 normal) {
    vec3 tnormalX = texture(normalSampler, t.uvX).xyz * 2.0 - 1.0;
    vec3 tnormalY = texture(normalSampler, t.uvY).xyz * 2.0 - 1.0;
    vec3 tnormalZ = texture(normalSampler, t.uvZ).xyz * 2.0 - 1.0;

    // Match the mirrored UVs.
    tnormalX.x *= t.axisSign.x;
    tnormalY.x *= t.axisSign.y;
    tnormalZ.x *= -t.axisSign.z;

    // Whiteout blend with the surface normal.
    vec3 absNormal = abs(normal);
    tnormalX = vec3(tnormalX.xy + normal.zy, absNormal.x * tnormalX.z);
    tnormalY = vec3(tnormalY.xy + normal.xz, absNormal.y * tnormalY.z);
    tnormalZ = vec3(tnormalZ.xy + normal.xy, absNormal.z * tnormalZ.z);

    // Swizzle each projection back to world space and blend.
    return normalize(tnormalX.zyx * t.weights.x + tnormalY.xzy * t.weights.y + tnormalZ.xyz * t.weights.z);
}
