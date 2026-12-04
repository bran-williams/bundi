// Displacement of tessellated terrain along its normal by the materials' height maps, used by the tessellation
// evaluation shader.
// Requires bundi/shaders/lib/triplanar.glsl, MAX_TERRAIN_MATERIALS, TERRAIN_BLEND_SHARPNESS,
// TERRAIN_HEIGHT_BLEND_CONTRAST, TERRAIN_DISPLACEMENT_FADE_START, TERRAIN_DISPLACEMENT_FADE_END and
// TERRAIN_MIN_SAMPLE_SPACING, the sampler terrain_orm (height in alpha), and the uniforms viewPosition,
// terrain_tessPixelsPerUnit and terrain_displacementStrength (multiplies every material's displacement).
#include "cubes/shaders/terrain_blend.glsl"

// x = the material's height (0 to 1), y = its displacement in world units.
vec2 terrainMaterialHeight(int id, TriplanarCoords t, float sampleSpacing) {
    vec4 material = terrain_materials[id];
    vec4 displacement = terrain_displacement[id];
    bool top = t.axisSign.y > 0.0;
    float yLayer = top ? material.x : material.y;
    vec2 yDisplacement = top ? displacement.xy : displacement.zw;

    // The mip level whose texels are as far apart as the generated vertices. Finer levels would alias: the surface
    // would shimmer as the tessellation changes.
    float lod = log2(max(sampleSpacing * material.z * float(textureSize(terrain_orm, 0).x), 1.0));
    float hx = textureLod(terrain_orm, vec3(t.uvX * material.z, material.y), lod).a;
    float hy = textureLod(terrain_orm, vec3(t.uvY * material.z, yLayer), lod).a;
    float hz = textureLod(terrain_orm, vec3(t.uvZ * material.z, material.y), lod).a;

    float height = hx * t.weights.x + hy * t.weights.y + hz * t.weights.z;
    float offset = (hx - displacement.w) * displacement.z * t.weights.x
                 + (hy - yDisplacement.y) * yDisplacement.x * t.weights.y
                 + (hz - displacement.w) * displacement.z * t.weights.z;
    return vec2(height, offset);
}

// The displacement along the normal at an undisplaced position, faded out with distance. Everything it reads is a
// function of the position, normal and materials, which neighboring patches interpolate identically along shared
// edges, so the displaced surface stays closed.
float terrainDisplacement(vec3 position, vec3 normal, vec3 materialIds, vec3 materialWeights) {
    float viewDistance = distance(viewPosition, position);
    float fade = (1.0 - smoothstep(TERRAIN_DISPLACEMENT_FADE_START, TERRAIN_DISPLACEMENT_FADE_END, viewDistance))
               * terrain_displacementStrength;
    if (fade <= 0.0) {
        return 0.0;
    }
    // The tessellation aims for vertices this far apart (see terrainEdgeLevel), but not closer than the maximum level
    // allows.
    float sampleSpacing = max(viewDistance / terrain_tessPixelsPerUnit, TERRAIN_MIN_SAMPLE_SPACING);
    TriplanarCoords t = computeTriplanar(position, normal, 1.0, TERRAIN_BLEND_SHARPNESS);
    ivec3 ids;
    vec3 weights = terrainMergeWeights(materialIds, materialWeights, ids);

    vec2 s0 = terrainMaterialHeight(ids.x, t, sampleSpacing);
    bool second = terrainHasSecond(ids);
    bool third = terrainHasThird(ids);
    if (!second && !third) {
        return s0.y * fade;
    }
    vec2 s1 = second ? terrainMaterialHeight(ids.y, t, sampleSpacing) : vec2(0.0);
    vec2 s2 = third ? terrainMaterialHeight(ids.z, t, sampleSpacing) : vec2(0.0);
    vec3 b = terrainBlendWeights(weights, vec3(s0.x, s1.x, s2.x));
    return (s0.y * b.x + s1.y * b.y + s2.y * b.z) * fade;
}
