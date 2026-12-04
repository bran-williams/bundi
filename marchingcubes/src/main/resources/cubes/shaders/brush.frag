#version 330 core

// The brush preview, blended over the HDR scene without depth testing; it does its own against a copy of the
// scene's depth. The shell is a faint glass, dimmer where the terrain hides it, outlined by its silhouette (a sphere)
// or its edges (a cube, a cylinder, a disc), with a glowing band where it cuts through the terrain: the outline of
// the area the brush will change.

in vec3 vWorldPos;
in vec3 vNormal;
in vec3 vLocal;          // position on the unit shape
in vec3 vLocalNormal;

out vec4 fragColor;

uniform sampler2D sceneDepth;
uniform vec2 screenSize;
uniform float nearPlane;
uniform float farPlane;
uniform vec3 cameraPosition;
uniform vec3 color;
uniform float bandWidth;      // how thick the band where the shell meets the terrain is, in world units
uniform float time;
uniform int shape;            // 0 sphere, 1 cube, 2 cylinder, 3 disc

float linearDepth(float depth) {
    float z = depth * 2.0 - 1.0;
    return 2.0 * nearPlane * farPlane / (farPlane + nearPlane - z * (farPlane - nearPlane));
}

// 1 on a line where `value` reaches 1, about two pixels wide whatever the distance.
float edgeLine(float value) {
    float width = max(fwidth(value) * 1.5, 1e-4);
    return 1.0 - smoothstep(0.0, width, 1.0 - value);
}

void main() {
    vec2 uv = gl_FragCoord.xy / screenSize;
    float scene = linearDepth(texture(sceneDepth, uv).r);
    float shell = linearDepth(gl_FragCoord.z);
    bool hidden = shell > scene + 0.02;

    vec3 N = normalize(vNormal);
    vec3 V = normalize(cameraPosition - vWorldPos);

    float outline;
    if (shape == 0) {
        // A sphere's outline is its silhouette.
        outline = pow(1.0 - abs(dot(N, V)), 3.0) * 0.8;
    } else if (shape == 1) {
        // A cube's edges: where the two largest coordinates both reach the faces.
        vec3 a = abs(vLocal);
        float middle = a.x + a.y + a.z - max(a.x, max(a.y, a.z)) - min(a.x, min(a.y, a.z));
        outline = edgeLine(middle);
    } else if (shape == 2) {
        // A cylinder's rims, seen from its side or its caps.
        float radial = length(vLocal.xz);
        outline = abs(vLocalNormal.y) > 0.5 ? edgeLine(radial) : edgeLine(abs(vLocal.y));
    } else {
        // A disc's rim, and a fainter ring halfway.
        float radial = length(vLocal.xz);
        outline = max(edgeLine(radial), edgeLine(radial * 2.0) * 0.35 * step(radial, 0.55));
    }

    float alpha = hidden ? 0.012 + outline * 0.25 : 0.035 + outline * 0.75;
    if (shape == 3) {
        // The plane is a guide, not a volume: a touch more fill so it reads as a surface.
        alpha += hidden ? 0.01 : 0.05;
    }

    float band = 1.0 - smoothstep(0.0, bandWidth, abs(scene - shell));
    float pulse = 0.8 + 0.2 * sin(time * 5.0);
    alpha += band * 0.85 * pulse;

    fragColor = vec4(color * (1.0 + band * 2.5 + outline), clamp(alpha, 0.0, 1.0));
}
