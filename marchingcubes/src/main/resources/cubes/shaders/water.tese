#version 400 core

// Displaces the subdivided water (water.tesc): the top of the water rises and falls with the small waves and the
// player's wake (water_surface.glsl), real bumps rather than shading alone. Falling water (the sides of streams) is
// left as it is, and the displacement fades out with distance from the camera.

layout(triangles, fractional_odd_spacing, ccw) in;

in vec3 tcWorldPos[];
in vec3 tcNormal[];
in vec4 tcLight[];
in vec4 tcFlow[];
in vec4 tcStream[];

out vec3 vWorldPos;
out vec3 vNormal;
out vec4 vLight;
out vec4 vFlow;
out vec4 vStream;
out float vViewDepth;
out float vSurfaceY;

uniform mat4 projectionMatrix;
uniform mat4 viewMatrix;
uniform vec3 cameraPosition;
uniform float time;

#include "cubes/shaders/water_surface.glsl"

precise gl_Position;

void main() {
    vec3 t = gl_TessCoord;
    precise vec3 world = t.x * tcWorldPos[0] + t.y * tcWorldPos[1] + t.z * tcWorldPos[2];
    vec3 normal = normalize(t.x * tcNormal[0] + t.y * tcNormal[1] + t.z * tcNormal[2]);
    vLight = t.x * tcLight[0] + t.y * tcLight[1] + t.z * tcLight[2];
    vFlow = t.x * tcFlow[0] + t.y * tcFlow[1] + t.z * tcFlow[2];
    vStream = t.x * tcStream[0] + t.y * tcStream[1] + t.z * tcStream[2];
    vSurfaceY = world.y;

    // Only the top of the water moves; the vertex normals (shared by neighboring faces) decide, so faces that meet
    // move alike along their shared edge.
    float top = smoothstep(0.7, 0.95, normal.y);
    float reach = 1.0 - smoothstep(WATER_DISPLACE_NEAR, WATER_DISPLACE_FAR, distance(world, cameraPosition));
    float weight = top * reach;
    if (weight > 0.0) {
        world.y += (wavesHeight(world.xz) + sampleWake(world.xz, world.y).z) * weight;
    }

    vWorldPos = world;
    vNormal = normal;
    vec4 view = viewMatrix * vec4(world, 1.0);
    vViewDepth = -view.z;
    gl_Position = projectionMatrix * view;
}
