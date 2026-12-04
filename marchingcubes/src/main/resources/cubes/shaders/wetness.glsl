// Water on the terrain (see WetnessFeature and WetnessVolume): a moving highlight pattern for thin running water.

float wetnessHash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float wetnessNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = wetnessHash(i), b = wetnessHash(i + vec2(1.0, 0.0));
    float c = wetnessHash(i + vec2(0.0, 1.0)), d = wetnessHash(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

// Bright streaks carried along the flow: two phases of the pattern, each moved by at most one flow length before
// it restarts, crossfaded so the restarts don't show (bounded, however long the world runs).
float wetnessStreaks(vec2 position, vec2 flow, float time) {
    float phase0 = fract(time * 0.6);
    float phase1 = fract(time * 0.6 + 0.5);
    vec2 stretch = vec2(3.0, 3.0);
    float a = wetnessNoise((position - flow * phase0 * 1.5) * stretch);
    float b = wetnessNoise((position - flow * phase1 * 1.5) * stretch + 17.0);
    float n = mix(a, b, abs(phase0 * 2.0 - 1.0));
    return smoothstep(0.62, 0.9, n);
}
