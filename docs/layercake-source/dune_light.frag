#version 440
#extension GL_GOOGLE_include_directive : require
#include "background_noise.glsl"
layout(location = 0) in vec2 v_uv;
layout(location = 0) out vec4 fragColor;
layout(std140, binding = 0) uniform buf {
    mat4 qt_Matrix;
    float qt_Opacity;
    float layercake_time;
    vec2 layercake_resolution;
    float scale;
    float height;
    float ridge_count;
    float warp;
    float light_angle;
    float light_height;
    float contrast;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 sand;
    vec3 clay;
    vec3 background;
} ubuf;

float ridgeAt(float x, float layer, float t) {
    float ridge;
    if (layer < 0.5)
        ridge = 0.62 - 0.68 * smoothstep(0.10, 1.05, x);
    else if (layer < 1.5)
        ridge = 0.75 - 0.65 * smoothstep(0.30, 1.07, x);
    else if (layer < 2.5)
        ridge = 0.70 - 0.13 * exp(-pow((x - 0.33) / 0.24, 2.0))
              - 0.29 * exp(-pow((x - 0.87) / 0.22, 2.0));
    else
        ridge = 0.56 + x * 0.46 + (layer - 3.0) * 0.13;
    float wave = sin(x * 4.0 + layer * 1.7 + t * 0.16) * 0.016;
    wave += (backgroundNoise(vec2(x * 3.0, layer * 3.1 + t * 0.02), ubuf.seed) - 0.5) * ubuf.warp * 0.10;
    return ridge + wave;
}
void main() {
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    vec2 res = max(ubuf.layercake_resolution, vec2(1));
    vec2 p = (v_uv - 0.5) * max(ubuf.scale, 0.01) / 1.3 + 0.5;
    float angle = radians(ubuf.light_angle);
    vec3 light = normalize(vec3(cos(angle), sin(angle), max(ubuf.light_height, 0.01)));
    vec3 color = ubuf.background * (0.94 + 0.06 * (1.0 - v_uv.y));
    color = mix(color, ubuf.clay, smoothstep(0.25, 1.0, v_uv.x) * (1.0 - v_uv.y) * 0.16);
    int count = int(clamp(floor(ubuf.ridge_count + 0.5), 1.0, 8.0));
    float textureAmount = 0.0;
    for (int i = 0; i < 8; ++i) {
        if (i >= count) break;
        float layer = float(i);
        float ridge = ridgeAt(p.x, layer, t);
        float d = p.y - ridge;
        float aa = max(fwidth(d), 0.0001);
        float mask = smoothstep(-aa, aa, d);
        float depth = max(d, 0.0);
        float slope = (ridgeAt(p.x + 0.002, layer, t) - ridge) / 0.002;
        float roll = 0.16 + layer * 0.025;
        float elevation = max(ubuf.height, 0.0) * 0.55 * exp(-depth / roll);
        float dy = -elevation / roll;
        vec3 normal = normalize(vec3(slope * dy, -dy, 1));
        float diffuse = max(dot(normal, light), 0.0);
        float shade = (0.30 + diffuse * 0.70) * (0.55 + 0.45 * exp(-depth * 5.0));
        shade = pow(max(shade, 0.001), max(ubuf.contrast, 0.01));
        vec3 pigment = mix(ubuf.sand, ubuf.clay, clamp(0.12 + layer * 0.20 + depth * 0.8, 0.0, 1.0));
        vec3 dune = pigment * shade * vec3(1.16, 0.95, 0.86)
                  + ubuf.sand * exp(-depth / 0.055) * max(ubuf.height, 0.0) * 0.58;
        color = mix(color, dune, mask);
        textureAmount = mix(textureAmount, 1.0, mask);
    }
    float pore = backgroundHash(floor(v_uv * res), ubuf.seed);
    float texture = (pore - 0.5) * 1.8 - pow(pore, 7.0) * 0.5 + 0.0625;
    color += texture * max(ubuf.grain, 0.0) * mix(0.35, 1.8, textureAmount) * (0.4 + 0.6 * color);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
