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
    float folds;
    float depth;
    float angle;
    float spread;
    float softness;
    float anchor_x;
    float anchor_y;
    float drift;
    float quiet_area;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 ivory;
    vec3 peach;
    vec3 shadow;
} ubuf;

void main() {
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    vec2 res = max(ubuf.layercake_resolution, vec2(1));
    vec2 p = (v_uv - vec2(ubuf.anchor_x, ubuf.anchor_y)) * vec2(res.x / res.y, 1);
    float count = clamp(ubuf.folds, 0.0, 12.0);
    float aa = 1.5 / res.y;
    float depth = max(ubuf.depth, 0.0);
    vec3 color = ubuf.ivory;
    for (int i = 0; i < 12; ++i) {
        float weight = clamp(count - float(i), 0.0, 1.0);
        float phase = backgroundHash(vec2(i, 0), ubuf.seed) * 6.2831853;
        float index = float(i) - (max(count, 1.0) - 1.0) * 0.5;
        float normalized = index / max((max(count, 1.0) - 1.0) * 0.5, 1.0);
        float fan = (index + normalized * normalized * 0.2) * ubuf.spread;
        float angle = radians(ubuf.angle + fan) + (sin(t * 0.4 + phase) - sin(phase)) * ubuf.drift;
        float d = dot(p, vec2(sin(angle), cos(angle)));
        float forward = dot(p, vec2(cos(angle), -sin(angle)));
        float ray = i == 0 ? 1.0 : smoothstep(0.0, 0.04, forward);
        float face = smoothstep(-aa, aa, d);
        // The shadow falls onto the face beyond the crease, leaving the
        // title-side sheet ivory. A broad peach return lights the fold.
        float shade = exp(-max(d, 0.0) / max(ubuf.softness * 2.4, aa)) * face;
        float returnLight = exp(-max(-d, 0.0) / max(ubuf.softness * 0.5, aa)) * (1.0 - face);
        float light = exp(-abs(d) / (0.002 + aa));
        color = mix(color, ubuf.peach, clamp(face * depth * weight * 0.65 * ray, 0.0, 1.0));
        color = mix(color, ubuf.shadow, clamp(shade * depth * weight * 2.2 * ray, 0.0, 1.0));
        color += ubuf.peach * returnLight * depth * weight * 0.20 * ray;
        color += vec3(light * depth * weight * 0.32 * ray);
    }
    float activity = mix(1.0, smoothstep(0.22, 0.52, v_uv.x), clamp(ubuf.quiet_area, 0.0, 1.0));
    color = mix(ubuf.ivory, color, activity);
    color += (backgroundHash(floor(v_uv * res), ubuf.seed) - 0.5) * max(ubuf.grain, 0.0);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
