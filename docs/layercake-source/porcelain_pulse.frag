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
    float ridges;
    float depth;
    float softness;
    float center_x;
    float center_y;
    float oval;
    float distortion;
    float light_angle;
    float quiet_area;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 ivory;
    vec3 mist;
    vec3 rose;
} ubuf;

float ripplePhase(vec2 p, float t) {
    float seedPhase = backgroundHash(vec2(2), ubuf.seed) * 6.2831853;
    float theta = atan(p.y, p.x);
    float radius = length(p * vec2(1.0, 1.0 / max(ubuf.oval, 0.1)));
    radius += ubuf.distortion * 0.065 *
        sin(theta * 3.0 + radius * 4.0 + t * 0.8 + seedPhase) * smoothstep(0.0, 0.25, radius);
    return radius * clamp(ubuf.ridges, 0.0, 32.0) * 3.4557519 - t * 1.4;
}
float relief(vec2 p, float t) {
    float phase = ripplePhase(p, t);
    float rounded = 0.5 + 0.5 * cos(phase);
    return pow(max(rounded, 0.00001), mix(3.0, 0.65, clamp(ubuf.softness, 0.0, 1.0)));
}
void main() {
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    vec2 res = max(ubuf.layercake_resolution, vec2(1));
    vec2 p = (v_uv - vec2(ubuf.center_x, ubuf.center_y)) * vec2(res.x / res.y, 1);
    float e = 1.0 / res.y;
    float h = relief(p, t);
    vec2 gradient = vec2(relief(p + vec2(e, 0), t) - relief(p - vec2(e, 0), t),
                         relief(p + vec2(0, e), t) - relief(p - vec2(0, e), t)) / (2.0 * e);
    float depth = max(ubuf.depth, 0.0);
    vec3 n = normalize(vec3(-gradient * depth * 0.09, 1));
    float angle = radians(ubuf.light_angle);
    vec3 light = normalize(vec3(cos(angle), sin(angle), 1.2));
    float lit = dot(n, light);
    float cycle = fract(ripplePhase(p, t) / 6.2831853);
    float trough = exp(-pow((cycle - 0.48) / 0.22, 2.0));
    float shade = clamp((0.82 - lit) * depth * 3.1 + trough * depth * 0.90, 0.0, 0.70);
    vec3 color = mix(ubuf.ivory, ubuf.mist, shade);
    float crestWidth = mix(0.013, 0.025, clamp(ubuf.softness, 0.0, 1.0));
    float crest = exp(-pow((cycle - 0.22) / crestWidth, 2.0));
    float pearly = pow(max(lit, 0.0), 18.0) * depth * 0.4 + crest * depth * 0.26;
    color += vec3(pearly);
    float lower = smoothstep(0.24, 0.92, v_uv.y) * smoothstep(0.38, 1.0, v_uv.x);
    color = mix(color, ubuf.rose, clamp(lower * depth * (1.3 + (1.0 - h) * 1.3), 0.0, 0.75));
    color += vec3(crest * depth * lower * 0.14);
    float activity = mix(1.0, smoothstep(0.15, 0.60, v_uv.x), clamp(ubuf.quiet_area, 0.0, 1.0));
    color = mix(ubuf.ivory, color, activity);
    color += (backgroundHash(floor(v_uv * res), ubuf.seed) - 0.5) * max(ubuf.grain, 0.0);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
