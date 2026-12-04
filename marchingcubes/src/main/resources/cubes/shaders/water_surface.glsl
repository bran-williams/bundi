// Shared by the water's shaders: the surface's small waves and the player's wake, so the displaced geometry and the
// shading agree. The including shader declares `uniform float time;`.

// The surface is raised by the waves and the wake (on top faces) within this distance of the camera, fading out
// beyond the near distance.
#define WATER_DISPLACE_NEAR 24.0
#define WATER_DISPLACE_FAR 40.0

// A few small waves (kept small: the grid is 1 unit): direction x, z, wavelength, amplitude.
const vec4 WATER_WAVES[3] = vec4[3](
        vec4(0.8, 0.6, 7.0, 0.035),
        vec4(-0.4, 0.9, 4.3, 0.025),
        vec4(0.2, -1.0, 2.7, 0.015));

// The player's wake (WakeField): per texel dh/dx, dh/dz, height and foam, over a square that follows the player.
uniform sampler2D wakeTexture;
uniform vec4 wakeArea;          // x, z of its corner, its width, the height of the surface it is on
uniform float wakeEnabled;

float wavePhase(int i, vec2 p, out vec2 direction, out float k) {
    direction = normalize(WATER_WAVES[i].xy);
    k = 6.2831853 / WATER_WAVES[i].z;
    float speed = sqrt(9.81 / k);
    return k * (dot(direction, p) - speed * time * 0.35);
}

// The waves' height at a point: each is amplitude * sin(phase).
float wavesHeight(vec2 p) {
    float height = 0.0;
    for (int i = 0; i < 3; i++) {
        vec2 direction;
        float k;
        height += WATER_WAVES[i].w * sin(wavePhase(i, p, direction, k));
    }
    return height;
}

// The waves' slopes (dh/dx, dh/dz) at a point.
vec2 wavesSlope(vec2 p) {
    vec2 slope = vec2(0.0);
    for (int i = 0; i < 3; i++) {
        vec2 direction;
        float k;
        float phase = wavePhase(i, p, direction, k);
        slope += direction * (k * WATER_WAVES[i].w * cos(phase));
    }
    return slope;
}

// The wake at a point on water whose (undisplaced) surface is at a height: slopes, height, foam. Zero off the grid,
// and on other water (a pool above or below the player's).
vec4 sampleWake(vec2 p, float surfaceHeight) {
    if (wakeEnabled < 0.5) {
        return vec4(0.0);
    }
    vec2 uv = (p - wakeArea.xy) / wakeArea.z;
    float layer = clamp(1.0 - abs(surfaceHeight - wakeArea.w) * 2.0, 0.0, 1.0);
    if (layer <= 0.0 || any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) {
        return vec4(0.0);
    }
    // An explicit level: this is sampled where neighboring pixels may not be (no derivatives), and has no mipmaps.
    return textureLod(wakeTexture, uv, 0.0) * layer;
}
