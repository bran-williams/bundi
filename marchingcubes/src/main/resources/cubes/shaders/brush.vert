#version 330 core

// The brush preview's shell: a unit shape (sphere, cube, cylinder or disc) placed by the model matrix.

layout (location = 0) in vec3 position;
layout (location = 1) in vec3 normal;

uniform mat4 projectionMatrix;
uniform mat4 viewMatrix;
uniform mat4 modelMatrix;

out vec3 vWorldPos;
out vec3 vNormal;
out vec3 vLocal;
out vec3 vLocalNormal;

void main() {
    vec4 world = modelMatrix * vec4(position, 1.0);
    vWorldPos = world.xyz;
    vNormal = normalize(mat3(modelMatrix) * normal);
    vLocal = position;
    vLocalNormal = normal;
    gl_Position = projectionMatrix * viewMatrix * world;
}
