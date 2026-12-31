// Shared deterministic noise for the native background presets.
float backgroundHash(vec2 p, float seed) {
    // Integer arithmetic makes shared lattice corners identical even when
    // the GPU compiler contracts/reassociates floating-point expressions.
    uvec2 key = uvec2(ivec2(floor(p)));
    uint h = key.x * 0x9e3779b9u ^ key.y * 0x85ebca6bu ^ floatBitsToUint(seed);
    h ^= h >> 16;
    h *= 0x7feb352du;
    h ^= h >> 15;
    h *= 0x846ca68bu;
    h ^= h >> 16;
    return float(h & 0x00ffffffu) / 16777216.0;
}
float backgroundNoise(vec2 p, float seed) {
    vec2 i = floor(p), f = p - i;
    f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(mix(backgroundHash(i, seed), backgroundHash(i + vec2(1, 0), seed), f.x),
               mix(backgroundHash(i + vec2(0, 1), seed), backgroundHash(i + vec2(1, 1), seed), f.x), f.y);
}
float backgroundFbm(vec2 p, float seed) {
    float result = 0.0, weight = 0.57;
    for (int i = 0; i < 3; ++i) {
        result += backgroundNoise(p, seed) * weight;
        p = mat2(0.8, -0.6, 0.6, 0.8) * p * 2.04 + 7.13;
        weight *= 0.5;
    }
    return result / 0.9975;
}
