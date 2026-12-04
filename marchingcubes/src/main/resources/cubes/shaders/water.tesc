#version 400 core

// Subdivides the water near the camera so the surface can be displaced (water.tese): edges are cut into pieces as
// small as the wake's cells close up, larger farther away, and not at all beyond the displacement's reach.
//
// Each edge's level depends only on its two ends, so the two triangles sharing an edge always cut it alike and the
// displaced surface has no cracks.

layout(vertices = 3) out;

in vec3 vWorldPos[];
in vec3 vNormal[];
in vec4 vLight[];
in vec4 vFlow[];
in vec4 vStream[];

out vec3 tcWorldPos[];
out vec3 tcNormal[];
out vec4 tcLight[];
out vec4 tcFlow[];
out vec4 tcStream[];

uniform vec3 cameraPosition;
uniform float time;

#include "cubes/shaders/water_surface.glsl"

// The smallest piece: a wake cell (WakeField.CELL). Pieces grow beyond this distance from the camera, in proportion.
#define WATER_SEGMENT 0.125
#define WATER_SEGMENT_GROWS 4.0
#define WATER_MAX_LEVEL 64.0

float edgeLevel(vec3 a, vec3 b) {
    float distanceToCamera = distance((a + b) * 0.5, cameraPosition);
    if (distanceToCamera > WATER_DISPLACE_FAR) {
        return 1.0;
    }
    float segment = WATER_SEGMENT * max(1.0, distanceToCamera / WATER_SEGMENT_GROWS);
    return clamp(distance(a, b) / segment, 1.0, WATER_MAX_LEVEL);
}

void main() {
    tcWorldPos[gl_InvocationID] = vWorldPos[gl_InvocationID];
    tcNormal[gl_InvocationID] = vNormal[gl_InvocationID];
    tcLight[gl_InvocationID] = vLight[gl_InvocationID];
    tcFlow[gl_InvocationID] = vFlow[gl_InvocationID];
    tcStream[gl_InvocationID] = vStream[gl_InvocationID];
    if (gl_InvocationID == 0) {
        // Edge i is opposite corner i.
        float outer0 = edgeLevel(vWorldPos[1], vWorldPos[2]);
        float outer1 = edgeLevel(vWorldPos[2], vWorldPos[0]);
        float outer2 = edgeLevel(vWorldPos[0], vWorldPos[1]);
        gl_TessLevelOuter[0] = outer0;
        gl_TessLevelOuter[1] = outer1;
        gl_TessLevelOuter[2] = outer2;
        gl_TessLevelInner[0] = max(outer0, max(outer1, outer2));
    }
}
