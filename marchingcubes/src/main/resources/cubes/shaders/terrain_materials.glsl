// Terrain materials: up to three per triangle, blended by the interpolated vertex weights and the materials' heights,
// each sampled with world-space triplanar projection from array textures.
// Requires bundi/shaders/lib/triplanar.glsl, MAX_TERRAIN_MATERIALS, TERRAIN_BLEND_SHARPNESS and
// TERRAIN_HEIGHT_BLEND_CONTRAST, and the samplers terrain_albedo (sRGB), terrain_normal and terrain_orm (ambient
// occlusion, roughness, metallic, height).
#include "cubes/shaders/terrain_blend.glsl"

struct TerrainSurface {
    vec3 albedo;    // linear
    vec3 normal;    // world space
    float ao;
    float roughness;
    float metallic;
    float height;
};

TerrainSurface sampleTerrainMaterial(int id, TriplanarCoords t, vec3 normal) {
    vec4 material = terrain_materials[id];
    // Surfaces facing up show the top layer in the Y projection; everything else shows the side layer.
    float yLayer = t.axisSign.y > 0.0 ? material.x : material.y;
    vec3 uvX = vec3(t.uvX * material.z, material.y);
    vec3 uvY = vec3(t.uvY * material.z, yLayer);
    vec3 uvZ = vec3(t.uvZ * material.z, material.y);

    vec3 albedo = texture(terrain_albedo, uvX).rgb * t.weights.x
                + texture(terrain_albedo, uvY).rgb * t.weights.y
                + texture(terrain_albedo, uvZ).rgb * t.weights.z;
    vec4 orm = texture(terrain_orm, uvX) * t.weights.x
             + texture(terrain_orm, uvY) * t.weights.y
             + texture(terrain_orm, uvZ) * t.weights.z;

    // Whiteout-blended triplanar normal mapping, as in triplanar.glsl.
    vec3 tnormalX = texture(terrain_normal, uvX).xyz * 2.0 - 1.0;
    vec3 tnormalY = texture(terrain_normal, uvY).xyz * 2.0 - 1.0;
    vec3 tnormalZ = texture(terrain_normal, uvZ).xyz * 2.0 - 1.0;
    tnormalX.x *= t.axisSign.x;
    tnormalY.x *= t.axisSign.y;
    tnormalZ.x *= -t.axisSign.z;
    vec3 absNormal = abs(normal);
    tnormalX = vec3(tnormalX.xy + normal.zy, absNormal.x * tnormalX.z);
    tnormalY = vec3(tnormalY.xy + normal.xz, absNormal.y * tnormalY.z);
    tnormalZ = vec3(tnormalZ.xy + normal.xy, absNormal.z * tnormalZ.z);
    vec3 mappedNormal = normalize(tnormalX.zyx * t.weights.x + tnormalY.xzy * t.weights.y
                                + tnormalZ.xyz * t.weights.z);

    return TerrainSurface(albedo, mappedNormal, orm.r, orm.g, orm.b, orm.a);
}

TerrainSurface sampleTerrain(vec3 position, vec3 normal, vec3 materialIds, vec3 materialWeights) {
    TriplanarCoords t = computeTriplanar(position, normal, 1.0, TERRAIN_BLEND_SHARPNESS);
    ivec3 ids;
    vec3 weights = terrainMergeWeights(materialIds, materialWeights, ids);

    TerrainSurface s0 = sampleTerrainMaterial(ids.x, t, normal);
    bool second = terrainHasSecond(ids);
    bool third = terrainHasThird(ids);
    if (!second && !third) {
        // Most triangles have a single material.
        return s0;
    }
    TerrainSurface s1 = s0;
    TerrainSurface s2 = s0;
    if (second) {
        s1 = sampleTerrainMaterial(ids.y, t, normal);
    }
    if (third) {
        s2 = sampleTerrainMaterial(ids.z, t, normal);
    }

    vec3 b = terrainBlendWeights(weights, vec3(s0.height, s1.height, s2.height));
    TerrainSurface terrain;
    terrain.albedo = s0.albedo * b.x + s1.albedo * b.y + s2.albedo * b.z;
    terrain.normal = normalize(s0.normal * b.x + s1.normal * b.y + s2.normal * b.z);
    terrain.ao = s0.ao * b.x + s1.ao * b.y + s2.ao * b.z;
    terrain.roughness = s0.roughness * b.x + s1.roughness * b.y + s2.roughness * b.z;
    terrain.metallic = s0.metallic * b.x + s1.metallic * b.y + s2.metallic * b.z;
    terrain.height = s0.height * b.x + s1.height * b.y + s2.height * b.z;
    return terrain;
}
