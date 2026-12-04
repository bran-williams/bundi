#version 330 core

// Water meshes (WaterVertexElements.WATER_FORMAT): attribute locations follow the format's order.
layout (location = 0) in vec3 position;
layout (location = 1) in vec3 normal;
layout (location = 2) in vec4 bakedLight;
layout (location = 3) in vec4 waterFlow;
layout (location = 4) in vec4 waterStream;

uniform mat4 projectionMatrix;
uniform mat4 viewMatrix;
uniform mat4 modelMatrix;

out vec3 vWorldPos;
out vec3 vNormal;
out vec4 vLight;
out vec4 vFlow;
out vec4 vStream;
out float vViewDepth;
out float vSurfaceY;

void main() {
    vec4 world = modelMatrix * vec4(position, 1.0);
    vWorldPos = world.xyz;
    vSurfaceY = world.y;
    vNormal = normalize(mat3(modelMatrix) * normal);
    vLight = bakedLight;
    vFlow = waterFlow;
    vStream = waterStream;
    vec4 view = viewMatrix * world;
    vViewDepth = -view.z;
    gl_Position = projectionMatrix * view;
}
