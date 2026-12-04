#version 330 core

// Water surface, drawn after the opaque scene into the HDR buffer (linear radiance). The scene's color and depth
// before the water are in sceneColor and sceneDepth. See WaterRenderPass.

in vec3 vWorldPos;
in vec3 vNormal;
in vec4 vLight;      // sky, red, green, blue light levels, 0..1
in vec4 vFlow;       // velocity x, velocity z (cells per second), falling 0..1, impact 0..1
in vec4 vStream;     // how far it has fallen (cells), how much it carries 0..1, a sheet's coverage 0..1, 1 if a sheet
                     // (2 if a fall in the open)
in float vViewDepth;
in float vSurfaceY;  // the surface's height before displacement: which water this is

out vec4 fragColor;

uniform sampler2D sceneColor;
uniform sampler2D sceneDepth;
uniform sampler2D waterNormals;   // RGB: tangent-space normal (Z up); A: foam pattern

uniform vec2 screenSize;
uniform float nearPlane;
uniform float farPlane;

uniform vec3 cameraPosition;
uniform vec3 cameraForward;
uniform float time;

uniform vec3 sunDirection;        // the direction the sun's light travels
uniform vec3 sunRadiance;
uniform vec3 skyRadiance;
uniform float fogDensity;

uniform vec3 absorption;          // per world unit, per channel: red fades first
uniform vec3 scatterColor;        // the color deep water takes on, relative to the light around it
uniform float bakedLightEnabled;
uniform float underwater;

#define MAX_RIPPLES 32
uniform vec4 ripples[MAX_RIPPLES];          // x, y (the surface it is on), z, start time
uniform float rippleStrength[MAX_RIPPLES];

#include "cubes/shaders/water_surface.glsl"

// The wake's slopes are exaggerated in the shading so it reads from a distance; its geometry is true to the field.
const float WAKE_NORMAL_GAIN = 1.3;

const float LIGHT_FALLOFF = 0.8;

// Falling water's streaks: the pattern is stretched down the fall (texture units per cell across it, and down it),
// and its two phases cycle this many times a second.
const vec2 STREAK_SCALE = vec2(0.9, 0.11);
const float STREAK_PHASES = 2.0;
const float GRAVITY = 9.81;

float lightCurve(float level) {
    return level <= 0.0 ? 0.0 : pow(LIGHT_FALLOFF, 15.0 * (1.0 - level));
}

float linearDepth(float depth) {
    float z = depth * 2.0 - 1.0;
    return 2.0 * nearPlane * farPlane / (farPlane + nearPlane - z * (farPlane - nearPlane));
}

vec3 sampleNormal(vec2 uv) {
    return texture(waterNormals, uv).xyz * 2.0 - 1.0;
}

// Two phases of the normal map scrolled along the flow, crossfaded so neither phase's restart shows. Each phase
// moves the texture by at most one flow length before restarting, so the distortion stays bounded however long the
// world runs.
vec3 flowNormal(vec2 uv, vec2 flow, float speed) {
    float phase0 = fract(time * speed);
    float phase1 = fract(time * speed + 0.5);
    vec3 n0 = sampleNormal(uv - flow * phase0);
    vec3 n1 = sampleNormal(uv - flow * phase1 + vec2(0.37, 0.61));
    return mix(n0, n1, abs(phase0 * 2.0 - 1.0));
}

// The foam pattern (alpha), advected the same bounded way.
float flowFoam(vec2 uv, vec2 flow, float speed) {
    float phase0 = fract(time * speed);
    float phase1 = fract(time * speed + 0.5);
    float f0 = texture(waterNormals, uv - flow * phase0).a;
    float f1 = texture(waterNormals, uv - flow * phase1 + vec2(0.53, 0.29)).a;
    return mix(f0, f1, abs(phase0 * 2.0 - 1.0));
}

// Water on a wall or falling is textured along two directions, x and z (both down y), blended by which way it faces
// (wB: how much it uses z). One projection along each fragment's own side direction would swirl wherever the surface
// turns, since that direction turns with it.
vec3 sideFlowNormal(vec2 uvA, vec2 uvB, float wB, vec2 flow, float speed) {
    if (wB < 0.01) {
        return flowNormal(uvA, flow, speed);
    }
    if (wB > 0.99) {
        return flowNormal(uvB, flow, speed);
    }
    return mix(flowNormal(uvA, flow, speed), flowNormal(uvB, flow, speed), wB);
}

float sideFoam(vec2 uvA, vec2 uvB, float wB, vec2 flow, float speed) {
    if (wB < 0.01) {
        return flowFoam(uvA, flow, speed);
    }
    if (wB > 0.99) {
        return flowFoam(uvB, flow, speed);
    }
    return mix(flowFoam(uvA, flow, speed), flowFoam(uvB, flow, speed), wB);
}

// Slopes (dh/dx, dh/dz) of the small waves, the ripple rings and the wake. A ripple shows only on water within
// about a cell of the surface it was made on.
vec2 waveSlopes(vec2 p, float height, vec4 wake) {
    vec2 slope = wavesSlope(p);
    for (int i = 0; i < MAX_RIPPLES; i++) {
        vec4 ripple = ripples[i];
        float strength = rippleStrength[i];
        float age = time - ripple.w;
        float layer = clamp(1.0 - abs(height - ripple.y), 0.0, 1.0);
        if (age < 0.0 || age > 4.0 || strength <= 0.0 || layer <= 0.0) {
            continue;
        }
        vec2 offset = p - ripple.xz;
        float dist = length(offset);
        float front = dist - age * 2.2;
        float envelope = exp(-front * front * 1.5) * exp(-age * 1.1) * strength * layer;
        slope += (offset / max(dist, 0.001)) * cos(front * 9.0) * envelope * 1.6;
    }
    return slope + wake.xy * WAKE_NORMAL_GAIN;
}

// A simple sky to reflect: brighter at the horizon, darker overhead, dim below it.
vec3 skyColor(vec3 direction) {
    float up = clamp(direction.y, -1.0, 1.0);
    vec3 zenith = skyRadiance * 0.75;
    vec3 horizon = skyRadiance * 1.15;
    vec3 ground = skyRadiance * 0.35;
    return up >= 0.0 ? mix(horizon, zenith, sqrt(up)) : mix(horizon, ground, sqrt(-up));
}

void main() {
    vec3 baseNormal = normalize(vNormal);
    bool top = abs(baseNormal.y) > 0.5;

    // Texture space: across flat water, and around and down falling water.
    vec2 uv, uvB;
    float wB;
    vec2 flow;
    float flowSpeed;
    float speed = length(vFlow.xy);
    if (top) {
        uv = vWorldPos.xz;
        uvB = uv;
        wB = 0.0;
        // The texture moves with the water: about its velocity in texture units (uv * 0.32 per cell, 0.35 phases a
        // second), plus a slow drift so still water isn't glassy.
        flow = vFlow.xy * 0.9 + vec2(0.06, 0.04);
        flowSpeed = 0.35;
    } else {
        // Facing along z, it runs across x; facing along x, across z (offset so the two don't line up).
        uv = vec2(vWorldPos.x, vWorldPos.y);
        uvB = vec2(vWorldPos.z + 17.3, vWorldPos.y);
        vec2 facing = pow(abs(baseNormal.xz) + 1e-4, vec2(4.0));
        wB = facing.x / (facing.x + facing.y);
        flow = vec2(0.0, -1.2);
        flowSpeed = 0.9;
    }
    vec3 detail = sideFlowNormal(uv * 0.32, uvB * 0.32, wB, flow, flowSpeed);

    // Falling water (the sides of streams and curtains, not their tops or the pool they land in): streaks pulled
    // down at the speed the water has reached after falling this far, so a fall visibly accelerates.
    float fallen = vStream.x;
    float stream = top ? 0.0 : clamp(fallen, 0.0, 1.0);
    // A sheet of water running over the terrain (see WaterMesher): how much of the ground it covers here, so it fades
    // out at its edges.
    float sheet = step(0.5, vStream.w);
    float ribbon = step(1.5, vStream.w);
    float coverage = mix(1.0, clamp(vStream.z, 0.0, 1.0), sheet);
    vec2 streakUV = uv * STREAK_SCALE, streakUVB = uvB * STREAK_SCALE;
    float fallSpeed = sqrt(2.0 * GRAVITY * max(fallen, 0.5));
    vec2 streakFlow = vec2(0.0, -fallSpeed * STREAK_SCALE.y / STREAK_PHASES);
    if (stream > 0.0) {
        detail = mix(detail, sideFlowNormal(streakUV, streakUVB, wB, streakFlow, STREAK_PHASES), stream);
    }
    vec2 drift = time * vec2(-0.006, 0.009);
    vec3 broad = mix(sampleNormal(uv * 0.07 + drift), sampleNormal(uvB * 0.07 + drift), wB);
    // The player's wake: slopes, height and foam (only on top of the water it is on).
    vec4 wake = top ? sampleWake(vWorldPos.xz, vSurfaceY) : vec4(0.0);
    vec2 slopes = waveSlopes(vWorldPos.xz, vSurfaceY, wake);
    // Ripples grow stronger with speed, and in falling water.
    float strength = mix(0.35, 0.6, max(vFlow.z, clamp(speed * 0.5, 0.0, 1.0)));

    vec3 tangent = abs(baseNormal.y) > 0.9 ? vec3(1.0, 0.0, 0.0)
            : normalize(cross(vec3(0.0, 1.0, 0.0), baseNormal));
    vec3 bitangent = normalize(cross(baseNormal, tangent));
    // Inside the wake the texture's ripples calm, so its waves stand out against them.
    float calm = 1.0 - 0.6 * clamp(length(wake.xy) * 3.0, 0.0, 1.0);
    vec2 tilt = (detail.xy + broad.xy * 0.7) * strength * calm;
    if (top) {
        tilt += vec2(-slopes.x, slopes.y);
    }
    vec3 normal = normalize(baseNormal + tangent * tilt.x + bitangent * tilt.y);

    vec3 view = normalize(cameraPosition - vWorldPos);
    // The back of a surface is the view from under the water, except for sheets and falls (thin water with air on
    // both sides): they look the same from either side.
    bool backFace = !gl_FrontFacing;
    bool fromBelow = backFace && sheet < 0.5;
    if (backFace) {
        normal = -normal;
    }

    // Light around the water: baked sky light dims it in caves; glowing materials tint it.
    float skyLight = mix(1.0, lightCurve(vLight.x), bakedLightEnabled);
    vec3 blockLight = vec3(lightCurve(vLight.y), lightCurve(vLight.z), lightCurve(vLight.w)) * bakedLightEnabled;
    float sunVisible = mix(1.0, smoothstep(0.35, 1.0, vLight.x), bakedLightEnabled);
    vec3 sunOnWater = sunRadiance * max(-normalize(sunDirection).y, 0.0) * sunVisible;
    vec3 ambient = skyRadiance * skyLight + blockLight * 0.6;

    // Refraction: the scene behind the surface, bent by the normal, more so where the water is thicker.
    vec2 screenUV = gl_FragCoord.xy / screenSize;
    float waterDistance = linearDepth(gl_FragCoord.z);
    float sceneDistance = linearDepth(texture(sceneDepth, screenUV).r);
    float thickness = max(sceneDistance - waterDistance, 0.0);
    // The wake bends the view through it a little more, so its waves wobble what is beneath.
    vec2 bend = normal.xz * 0.04 + wake.xy * 0.03;
    // A sheet is thin, but the ground under it wobbles visibly as it runs.
    float bendScale = max(clamp(thickness * 0.4, 0.0, 1.0), sheet * 0.35);
    vec2 offsetUV = clamp(screenUV + bend * bendScale, vec2(0.001), vec2(0.999));
    float offsetDepth = texture(sceneDepth, offsetUV).r;
    float offsetDistance = linearDepth(offsetDepth);
    if (offsetDistance < waterDistance) {
        // That sample is in front of the water: don't bend.
        offsetUV = screenUV;
        offsetDepth = texture(sceneDepth, screenUV).r;
        offsetDistance = sceneDistance;
    }
    vec3 behind = texture(sceneColor, offsetUV).rgb;
    float travel = offsetDepth >= 1.0 ? 80.0 : max(offsetDistance - waterDistance, 0.0);
    // A stream or curtain is a thin sheet with air behind it, not water all the way to what is behind it: light
    // crosses only its thickness (twice its radius, which grows with the square root of what it carries).
    // It is still drawn with some body, so a fall reads as water rather than glass.
    travel = mix(travel, max(sqrt(vStream.y) * 2.0, 1.2), stream);
    // A sheet takes on the water's color however thin it is (running water is stirred up and catches the light).
    travel = mix(travel, max(travel, 2.5), sheet);
    if (!fromBelow && offsetDepth < 1.0 && stream < 1.0) {
        // The light lost on its way down to what is behind the surface, over its depth below it: deep floors are
        // darker and bluer than shallow ones, as well as farther along the view.
        float behindDepth = travel / max(dot(normalize(cameraPosition - vWorldPos) * -1.0,
                normalize(cameraForward)), 0.05) * abs(normalize(vWorldPos - cameraPosition).y);
        behind *= exp(-absorption * behindDepth * (1.0 - stream));
    }

    // Depth color: light is absorbed (red first), and scattered light of the water's color fills in.
    vec3 transmittance = exp(-absorption * travel);
    vec3 scatter = scatterColor * (ambient + sunOnWater * 0.08);
    vec3 underColor = behind * transmittance + scatter * (vec3(1.0) - transmittance);

    // Reflection of the sky and the sun, mixed by Fresnel.
    vec3 reflected = reflect(-view, normal);
    vec3 reflection = skyColor(reflected) * skyLight;
    vec3 halfway = normalize(-normalize(sunDirection) + view);
    vec3 sunSpecular = sunRadiance * pow(max(dot(normal, halfway), 0.0), 600.0) * 6.0 * sunVisible;
    float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(normal, view), 0.0), 5.0);

    vec3 color;
    if (fromBelow) {
        // From under the water: the world above, bent into view, until total internal reflection near grazing.
        float facing = max(dot(normal, view), 0.0);
        float internal = smoothstep(0.75, 0.6, facing);
        color = mix(behind * 0.9, scatter, internal);
    } else {
        color = mix(underColor, reflection, fresnel) + sunSpecular;
        // The wake's crests catch more light (thin water, lit through) and its troughs less.
        color *= 1.0 + clamp(wake.z * 3.0, -0.12, 0.2);
    }

    // Foam, from three narrow sources:
    // - the contact line, where the surface meets the ground: measured as vertical depth, so it is the same thin line
    //   from any angle (view thickness is along the view axis; turn it into distance along the ray, then vertical);
    // - fast water only (above about a cell per second);
    // - where falling water lands (impact);
    // - the player's wake: breaking crests, the bow, splashes (WakeField's foam);
    // - air taken in by falling water: faint white streaks, a little more the farther it has fallen.

    vec3 ray = -view;
    float alongRay = thickness / max(dot(ray, normalize(cameraForward)), 0.05);
    float verticalDepth = alongRay * abs(ray.y);
    // (A sheet is shallow everywhere: it has no contact line of its own.)
    float contact = top && !fromBelow ? (1.0 - smoothstep(0.02, 0.12, verticalDepth)) * (1.0 - sheet) : 0.0;
    float fast = smoothstep(1.0, 2.0, speed) * 0.6;
    float impact = vFlow.w * 0.95;
    float wakeFoam = fromBelow ? 0.0 : wake.w;
    // (Falling water breaks up and takes in air quickly: much of a tall fall is white.)
    float aeration = stream * clamp(0.12 + fallen * 0.035, 0.0, 0.5);
    float amount = max(max(contact, fast), max(max(impact, wakeFoam), aeration));
    float foamPattern = sideFoam(uv * 0.45, uvB * 0.45, wB, flow, flowSpeed);
    if (stream > 0.0) {
        foamPattern = mix(foamPattern, sideFoam(streakUV * vec2(1.6, 1.0), streakUVB * vec2(1.6, 1.0), wB,
                streakFlow, STREAK_PHASES), stream);
    }
    // Coverage: small amounts give sparse flecks, only amounts near 1 give solid foam.
    float foam = smoothstep(1.0 - amount, 1.0 - amount + 0.15, foamPattern) * 0.85;
    vec3 foamColor = vec3(0.85, 0.9, 0.92) * (ambient + sunOnWater * 0.25);
    color = mix(color, foamColor, foam);
    // Between the streaks, falling water is brighter and milkier (aerated), more so the farther it has fallen, and
    // unevenly: thicker and thinner strands run down it with the streaks.
    float aerated = max(vFlow.z * 0.15, stream * 0.1);
    float milk = stream * (0.1 + 0.25 * smoothstep(2.0, 14.0, fallen)) * (0.5 + foamPattern);
    color = mix(color, foamColor, clamp(milk, 0.0, 0.5) * (1.0 - foam));
    color *= 1.0 + aerated * (1.0 - foam);

    // The scene's fog, as the terrain gets it. Under water, the underwater pass fogs everything instead.
    if (underwater < 0.5) {
        color = mix(color, skyRadiance, clamp(1.0 - exp(-vViewDepth * fogDensity), 0.0, 1.0));
    }
    // A sheet's edge fades into the ground under it. A fall in the open frays along its streaks instead: strands
    // reach past its edges and gaps open inside them, and through the gaps shows whatever is behind, other water too
    // (a fall's start in front of the sheet feeding it). Fading would show only the scene without water there.
    // (The fray follows the streaks' normals, which vary smoothly across them, not the patchy foam pattern, whose
    // flat areas would cut the fade off along a straight line.)
    if (stream * ribbon > 0.5) {
        float strands = clamp(0.5 + detail.x * 0.7 + detail.y * 0.3, 0.0, 1.0);
        if (coverage + (strands - 0.5) * 0.9 < 0.5) {
            discard;
        }
        coverage = 1.0;
    }
    color = mix(texture(sceneColor, screenUV).rgb, color, coverage);
    fragColor = vec4(color, 1.0);
}
