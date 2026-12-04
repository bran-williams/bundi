#version 330 core

// Spray droplets as points: position, and (how far through its life 0..1, size in world units).
layout (location = 0) in vec3 position;
layout (location = 1) in vec2 lifeSize;

uniform mat4 projectionMatrix;
uniform mat4 viewMatrix;
uniform float pixelsPerUnit;   // at one unit from the camera

out float vFade;

void main() {
    vec4 view = viewMatrix * vec4(position, 1.0);
    gl_Position = projectionMatrix * view;
    float distance = max(-view.z, 0.1);
    gl_PointSize = clamp(lifeSize.y * pixelsPerUnit / distance, 1.0, 24.0);
    // Fade in quickly, out slowly.
    vFade = smoothstep(0.0, 0.1, lifeSize.x) * (1.0 - smoothstep(0.5, 1.0, lifeSize.x));
}
