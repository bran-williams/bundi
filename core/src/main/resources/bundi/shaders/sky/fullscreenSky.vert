#version 330 core

layout (location = 0) in vec2 position;

out vec3 passDirection;

// Inverse of (projection * view) where the view matrix has its translation removed.
uniform mat4 inverseViewProjectionMatrix;

void main() {
    // Place the quad on the far plane (depth = 1.0). With a LEQUAL depth test against the scene's depth, only pixels
    // without geometry pass.
    gl_Position = vec4(position, 1.0, 1.0);

    // Unproject this corner of the far plane into world-space. The view translation is removed, so this is the
    // direction from the camera. Points on a plane interpolate linearly in screen-space, so this is exact per pixel.
    vec4 farPoint = inverseViewProjectionMatrix * vec4(position, 1.0, 1.0);
    passDirection = farPoint.xyz / farPoint.w;
}
