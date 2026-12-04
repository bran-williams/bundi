// Tessellation levels for displaced terrain, used by the tessellation control shader.
// Requires MAX_TERRAIN_MATERIALS, TERRAIN_MAX_TESS_LEVEL and TERRAIN_DISPLACEMENT_FADE_END, and the uniforms
// viewPosition, terrain_tessPixelsPerUnit (pixels per world unit at distance 1, divided by the target edge length in
// pixels) and terrain_displacementStrength.
#include "cubes/shaders/terrain_uniforms.glsl"

// The largest displacement scale of a vertex's own material, the one its one-hot weights select.
float terrainVertexDisplacement(vec3 materialIds, vec3 materialWeights) {
    int id = int(dot(materialIds, materialWeights) + 0.5);
    vec4 displacement = terrain_displacement[id];
    return max(displacement.x, displacement.z);
}

// The level of the edge from a to b: enough segments that each covers about the target length on screen, up to the
// maximum level. Edges with no displacement at either end, or entirely beyond the displacement fade, stay whole.
// It depends only on the endpoints, symmetrically, so both triangles sharing an edge choose the same level and the
// displaced mesh does not crack.
float terrainEdgeLevel(vec3 a, vec3 b, float displacementA, float displacementB) {
    if (terrain_displacementStrength <= 0.0 || max(displacementA, displacementB) <= 0.0) {
        return 1.0;
    }
    float edgeLength = distance(a, b);
    float midDistance = distance(viewPosition, (a + b) * 0.5);
    if (midDistance - edgeLength * 0.5 > TERRAIN_DISPLACEMENT_FADE_END) {
        return 1.0;
    }
    float level = edgeLength * terrain_tessPixelsPerUnit / max(midDistance, 1e-3);
    return clamp(level, 1.0, TERRAIN_MAX_TESS_LEVEL);
}
