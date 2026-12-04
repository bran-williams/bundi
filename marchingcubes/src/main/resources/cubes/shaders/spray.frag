#version 330 core

// A soft, round droplet, added to the HDR scene.
in float vFade;

out vec4 fragColor;

uniform vec3 light;   // the sky and sun light it catches

void main() {
    vec2 offset = gl_PointCoord * 2.0 - 1.0;
    float radius = dot(offset, offset);
    if (radius > 1.0) {
        discard;
    }
    float alpha = (1.0 - radius) * vFade * 0.7;
    fragColor = vec4(light * vec3(0.9, 0.95, 1.0), alpha);
}
