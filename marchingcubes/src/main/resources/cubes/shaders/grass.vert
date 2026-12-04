#version 330 core

// Grass: one stored clump per `clumpDivisor` instances, each instance one blade of it (see GrassScatter for the
// clump layout, GrassRenderPass for the drawing). The blade is a model in blade space (GrassModel): standing on the
// origin, one unit tall, y up the blade, x across, z forward.
//
// Every blade bends along a quadratic Bezier curve whose control points follow "Responsive Real-Time Grass Rendering
// for General 3D Scenes" (Jahrmann & Wimmer, 2017): the tip is moved by the blade's lean, the wind and the player,
// then corrected so the blade keeps its length and stays above the ground. A model vertex rides the curve at its
// height (y), offset across and forward from it in the curve's frame, so models keep their own shape as they bend.

layout (location = 0) in vec4 clumpRoot;      // root within the patch's position range (xyz), rank: 0..1
layout (location = 1) in vec4 clumpShape;     // facing (of a turn), height, width, random: 0..1
layout (location = 2) in vec4 clumpLight;     // baked sky, red, green and blue light: 0..1
layout (location = 3) in vec4 clumpGround;    // ground normal (octahedral, 0..1), material id / 255, random
layout (location = 4) in vec3 meshPosition;
layout (location = 5) in vec3 meshNormal;
layout (location = 6) in vec2 meshUv;
layout (location = 7) in vec4 meshColor;
layout (location = 8) in vec2 meshSpine;      // the middle of the model at this vertex's height (x, z)

uniform mat4 projectionMatrix;
uniform mat4 viewMatrix;
uniform vec3 patchOrigin;        // the section's origin in world units
uniform vec3 positionMin;        // what stored positions of 0 and 1 stand for, section-local
uniform vec3 positionExtent;
uniform vec3 cameraPosition;
uniform float time;
uniform vec4 densityDistances;   // all clumps until x, the minimum density from y, fading out from z to w
uniform float minDensity;
uniform float rankFade;
uniform vec2 clumpDistances;     // all blades of a clump until x, one from y
uniform float maxWidening;
uniform vec3 windDirection;      // horizontal, unit length
uniform float windStrength;
uniform vec4 interactor;         // the player's feet (xyz) and how far it pushes grass aside (w)

// The kind of grass being drawn (GrassType).
uniform vec2 heightRange;
uniform vec2 widthRange;
uniform int clumpBlades;         // blades per clump up close
uniform int clumpDivisor;        // blades per clump in this draw: instances per stored clump
uniform float clumpRadius;
uniform float lean;
uniform float thicken;           // 0 for models with volume

// The ground's color at the root: the terrain albedo array, by material.
uniform sampler2DArray terrainAlbedo;
uniform float materialLayers[64];
uniform float materialTiles[64];
uniform float groundColorLod;

out vec3 vWorldPos;
out vec3 vNormal;
out vec3 vGroundNormal;
out vec4 vLight;
out float vHeight;               // 0 at the root, 1 at the top of the model
out float vVariation;            // per blade, 0..1
out float vViewDepth;
out float vFar;                  // 0 up close, 1 where clumps thin to their least
out vec2 vUv;
out vec4 vColor;
out vec3 vGroundColor;

#include "cubes/shaders/grass_common.glsl"

// The fraction of clumps drawn at a distance: GrassSettings.densityAt.
float densityAt(float distance) {
    float density = mix(1.0, minDensity, smoothstep(densityDistances.x, densityDistances.y, distance));
    return density * (1.0 - smoothstep(densityDistances.z, densityDistances.w, distance));
}

// The blades of a clump drawn at a distance, as a fraction: GrassSettings.bladesAt.
float bladesAt(float distance) {
    float blades = float(clumpBlades);
    return blades + (1.0 - blades) * smoothstep(clumpDistances.x, clumpDistances.y, distance);
}

// Reverses GrassScatter.encodeOctahedral; y is the axis the upper half is centered on.
vec3 decodeOctahedral(vec2 encoded) {
    vec2 e = encoded * 2.0 - 1.0;
    vec3 n = vec3(e.x, 1.0 - abs(e.x) - abs(e.y), e.y);
    if (n.y < 0.0) {
        vec2 folded = (1.0 - abs(n.zx)) * vec2(n.x >= 0.0 ? 1.0 : -1.0, n.z >= 0.0 ? 1.0 : -1.0);
        n.xz = folded;
    }
    return normalize(n);
}

void main() {
    vec3 clumpCenter = patchOrigin + positionMin + clumpRoot.xyz * positionExtent;
    float rank = clumpRoot.w;
    float random = clumpShape.w;
    vec3 groundNormal = decodeOctahedral(clumpGround.xy);
    int material = clamp(int(clumpGround.z * 255.0 + 0.5), 0, 63);

    // This blade of the clump: the first at the clump's root, the rest on a sunflower spiral around it, in the plane
    // of the ground.
    int blade = gl_InstanceID % max(clumpDivisor, 1);
    float bladeRandom = grassHash(vec2(random * 97.0 + float(blade) * 13.7, clumpGround.w * 61.0 + float(blade)));
    float bladeRandom2 = grassHash(vec2(bladeRandom * 41.0, float(blade) * 7.3 + random));
    vec3 across = normalize(cross(vec3(0.0, 0.0, 1.0), groundNormal));
    vec3 along = cross(groundNormal, across);
    vec3 root = clumpCenter;
    if (blade > 0) {
        float radius = clumpRadius * sqrt((float(blade) + 0.5) / float(clumpBlades)) * (0.7 + 0.6 * bladeRandom);
        float angle = float(blade) * 2.39996 + random * 6.28318531;
        root += (across * cos(angle) + along * sin(angle)) * radius;
    }

    float height = mix(heightRange.x, heightRange.y, clumpShape.y);
    float widthScale = mix(widthRange.x, widthRange.y, clumpShape.z);
    float facingTurns = clumpShape.x;
    if (blade > 0) {
        height *= 0.7 + 0.45 * bladeRandom2;
        widthScale *= 0.8 + 0.4 * bladeRandom;
        facingTurns += (bladeRandom - 0.5) * 0.3;
    }

    // Level of detail: blades about to be dropped (their clump ranked above the density at this distance, or their
    // place in the clump past the blades kept) shrink away, so thinning fades instead of popping; the blades left
    // grow wider to keep the ground covered.
    float distance = length(clumpCenter - cameraPosition);
    float density = densityAt(distance);
    float blades = bladesAt(distance);
    float shown = clamp((density - rank) / rankFade, 0.0, 1.0) * clamp(blades - float(blade), 0.0, 1.0);
    float coverage = density * blades / float(clumpBlades);
    widthScale *= clamp(inversesqrt(max(coverage, 0.01)), 1.0, maxWidening) * shown;
    height *= mix(0.25, 1.0, shown);

    // The blade's frame: mostly upright, a little toward the ground's normal, facing its own way.
    vec3 up = normalize(mix(vec3(0.0, 1.0, 0.0), groundNormal, 0.25));
    float angle = facingTurns * 6.28318531;
    vec3 facing = vec3(cos(angle), 0.0, sin(angle));
    vec3 side = normalize(cross(up, facing));
    vec3 front = cross(side, up);

    // Where the tip wants to be, relative to the root: leaning forward...
    vec3 tip = up * height + front * height * lean * (0.6 + 0.8 * bladeRandom2);

    // ...bent by gusts rolling across the field with the wind, with a quicker sway and flutter of its own...
    vec2 gustUv = root.xz * 0.045 - windDirection.xz * time * 0.6;
    float gust = grassNoise(gustUv) * 0.65 + grassNoise(gustUv * 2.3 + 17.0) * 0.35;
    float sway = sin(time * (1.7 + 0.6 * bladeRandom) + dot(root.xz, vec2(0.37, 0.53)) + bladeRandom * 6.0);
    float bend = windStrength * (0.2 + 1.1 * gust * gust) + 0.06 * sway * (0.5 + windStrength);
    tip += windDirection * bend * height;
    tip += side * 0.05 * height * sin(time * 4.3 + bladeRandom * 9.0) * windStrength;

    // ...and pushed down and away by the player walking through it.
    vec3 away = root - interactor.xyz;
    float pushed = (1.0 - smoothstep(interactor.w * 0.35, interactor.w, length(away.xz)))
            * (1.0 - smoothstep(0.4, 1.2, abs(away.y)));
    vec2 pushDirection = normalize(away.xz + vec2(bladeRandom, 1.0 - bladeRandom) * 1e-3);
    tip += vec3(pushDirection.x, -0.6, pushDirection.y) * pushed * height * 1.6;

    // Keep it a blade: the tip stays above the ground, the control point rises as far as the blade stands, and both
    // are scaled so the curve keeps the blade's height as its length.
    tip -= up * min(dot(up, tip), 0.0);
    float projected = length(tip - up * dot(tip, up));
    float ratio = projected / max(height, 1e-4);
    vec3 control = up * height * max(1.0 - ratio, 0.05 * max(ratio, 1.0));
    float chord = length(tip);
    float polyline = length(control) + length(tip - control);
    float scale = height / max((2.0 * chord + polyline) / 3.0, 1e-4);
    control *= scale;
    tip = control + scale * (tip - control);

    // The point of the curve at this vertex's height, and the curve's frame there.
    float t = clamp(meshPosition.y, 0.0, 1.0);
    vec3 a = control * t;
    vec3 b = mix(control, tip, t);
    vec3 spine = mix(a, b, t);
    vec3 tangent = normalize(b - a + up * 1e-4);
    vec3 bentSide = normalize(side - tangent * dot(side, tangent));
    vec3 bentFront = cross(bentSide, tangent);

    // Seen edge-on, a flat blade thins to nothing; turn it toward the camera instead (view-space thickening).
    if (thicken > 0.0) {
        vec3 toCamera = normalize(cameraPosition - (root + spine));
        float edgeOn = 1.0 - abs(dot(bentFront, toCamera));
        vec3 screenSide = normalize(cross(tangent, toCamera) + bentSide * 1e-4);
        screenSide *= dot(screenSide, bentSide) < 0.0 ? -1.0 : 1.0;
        bentSide = normalize(mix(bentSide, screenSide, edgeOn * edgeOn * thicken));
        bentFront = cross(bentSide, tangent);
    }

    // Width scales the model about its spine, so a curled blade keeps its curl as it widens.
    vec2 offset = meshSpine + (meshPosition.xz - meshSpine) * widthScale;
    vec3 world = root + spine + (bentSide * offset.x + bentFront * offset.y) * height;

    // A wide model (a clump of cards) follows the slope: each vertex rises or sinks with the ground, as a plane, under
    // its offset from the root, so the downhill side doesn't float. Negligible for single blades. What the model has
    // below its root (y < 0) is buried.
    vec3 flatOffset = (side * offset.x + front * offset.y) * height;
    float rise = -(groundNormal.x * flatOffset.x + groundNormal.z * flatOffset.z) / max(groundNormal.y, 0.5)
            - flatOffset.y;
    world.y += rise;
    world += up * min(meshPosition.y, 0.0) * height;

    // The model's normal, carried into the bent frame. Far away, blades take the ground's normal, which keeps them
    // from glittering and blends them into the terrain.
    vec3 normal = normalize(bentSide * meshNormal.x + tangent * meshNormal.y + bentFront * meshNormal.z);
    float far = smoothstep(densityDistances.x * 0.5, densityDistances.y, distance);
    vNormal = normalize(mix(normal, groundNormal, 0.15 + 0.6 * far));

    vGroundColor = textureLod(terrainAlbedo, vec3(clumpCenter.xz * materialTiles[material],
            materialLayers[material]), groundColorLod).rgb;
    vFar = far;
    vWorldPos = world;
    vGroundNormal = groundNormal;
    vLight = clumpLight;
    vHeight = t;
    vVariation = bladeRandom;
    vUv = meshUv;
    vColor = meshColor;

    vec4 viewPosition = viewMatrix * vec4(world, 1.0);
    vViewDepth = -viewPosition.z;
    gl_Position = projectionMatrix * viewPosition;
}
