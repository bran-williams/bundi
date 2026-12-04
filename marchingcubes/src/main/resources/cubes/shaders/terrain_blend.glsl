// Blending between the (up to) three materials of a terrain triangle. Requires TERRAIN_HEIGHT_BLEND_CONTRAST.
#include "cubes/shaders/terrain_uniforms.glsl"

// Converts the ids to ints and merges the weights of repeated ids into their first occurrence, so each distinct
// material is sampled once. Which ids are distinct is the same for the whole triangle (the ids are flat), so
// branching on it is uniform and keeps texture derivatives valid.
vec3 terrainMergeWeights(vec3 materialIds, vec3 materialWeights, out ivec3 ids) {
    ids = ivec3(materialIds + 0.5);
    vec3 weights = max(materialWeights, vec3(0.0));
    if (ids.y == ids.x) {
        weights.x += weights.y;
        weights.y = 0.0;
    }
    if (ids.z == ids.x) {
        weights.x += weights.z;
        weights.z = 0.0;
    } else if (ids.z == ids.y) {
        weights.y += weights.z;
        weights.z = 0.0;
    }
    return weights;
}

bool terrainHasSecond(ivec3 ids) {
    return ids.y != ids.x;
}

bool terrainHasThird(ivec3 ids) {
    return ids.z != ids.x && ids.z != ids.y;
}

// Height-based blending. Each material's weight is scaled by 2^(contrast * height), so where materials overlap the
// higher one shows, e.g. stones poking out of grass, and transitions follow the shapes in the height maps instead of
// fading evenly. Equal heights (materials without height maps) keep the plain weights, and a material with zero
// weight stays at zero, so triangles sharing an edge agree on the blend along it (and on its displacement).
vec3 terrainBlendWeights(vec3 weights, vec3 heights) {
    float highest = max(max(heights.x, heights.y), heights.z);
    vec3 blend = weights * exp2((heights - highest) * TERRAIN_HEIGHT_BLEND_CONTRAST);
    return blend / max(blend.x + blend.y + blend.z, 1e-6);
}
