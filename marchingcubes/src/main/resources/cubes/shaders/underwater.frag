#version 330 core

// The view from under water: everything is absorbed and tinted by the water between it and the camera, and
// wobbles a little. Reads a copy of the finished scene (with the water surface) and overwrites the HDR buffer.

in vec2 textureCoordinates;

out vec4 fragColor;

uniform sampler2D sceneColor;
uniform sampler2D sceneDepth;
uniform float nearPlane;
uniform float farPlane;
uniform float time;
uniform vec3 absorption;
uniform vec3 scatter;     // the water's color in the light where the camera is
uniform mat4 inverseProjection;
uniform mat4 inverseView;
uniform float surfaceHeight;  // the camera's water surface (world y), for how deep each point is

float linearDepth(float depth) {
    float z = depth * 2.0 - 1.0;
    return 2.0 * nearPlane * farPlane / (farPlane + nearPlane - z * (farPlane - nearPlane));
}

void main() {
    vec2 wobble = vec2(sin(textureCoordinates.y * 40.0 + time * 2.1), cos(textureCoordinates.x * 34.0 + time * 1.7))
            * 0.0025;
    vec2 uv = clamp(textureCoordinates + wobble, vec2(0.001), vec2(0.999));
    float depth = texture(sceneDepth, uv).r;
    float dist = depth >= 1.0 ? 200.0 : linearDepth(depth);
    vec3 transmittance = exp(-absorption * dist);
    vec3 seen = texture(sceneColor, uv).rgb;
    if (depth < 1.0) {
        // The light lost on its way down to what we see: the deeper below the surface, the darker and bluer.
        vec4 view = inverseProjection * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
        vec3 world = (inverseView * vec4(view.xyz / view.w, 1.0)).xyz;
        seen *= exp(-absorption * max(surfaceHeight - world.y, 0.0));
    }
    vec3 color = seen * transmittance + scatter * (vec3(1.0) - transmittance);
    fragColor = vec4(color, 1.0);
}
