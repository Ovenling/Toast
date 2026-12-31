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
    float radius;
    float center_x;
    float center_y;
    float softness;
    float glow;
    float rim_width;
    float light_angle;
    float drift;
    float quiet_area;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 background;
    vec3 apricot;
    vec3 ivory;
} ubuf;

void main() {
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    vec2 res = max(ubuf.layercake_resolution, vec2(1));
    vec2 center = vec2(ubuf.center_x, ubuf.center_y);
    center += vec2(sin(t * 0.43), sin(t * 0.31)) * ubuf.drift;
    vec2 p = (v_uv - center) * vec2(res.x / res.y, 1);
    float distance = length(p) - max(ubuf.radius, 0.001);
    float aa = 1.5 / res.y;
    float outside = smoothstep(-aa, aa, distance);
    float angle = radians(ubuf.light_angle) + t * 0.2;
    vec2 light = vec2(cos(angle), sin(angle));
    vec2 direction = p / max(length(p), 0.00001);
    float primary = pow(max(dot(direction, light), 0.0), 4.0);
    vec2 lowerLight = vec2(light.x, -light.y);
    float lower = pow(max(dot(direction, lowerLight), 0.0), 12.0) * 0.65;
    float softness = max(ubuf.softness, aa);
    float materialNoise = backgroundFbm(p * 5.0 + vec2(t * 0.05), ubuf.seed);
    float feather = 0.75 + materialNoise * 0.5;
    float haze = exp(-max(distance, 0.0) / (softness * feather)) * outside;
    haze *= 0.25 + primary * 1.8 + lower * 1.2;
    float inner = exp(-max(-distance, 0.0) / (softness * 0.13)) * (1.0 - outside);
    float width = max(ubuf.rim_width, aa) * (0.3 + primary * 1.7 + lower * 0.8);
    float rim = exp(-abs(distance) / max(width, aa));
    float core = exp(-abs(distance) / max(width * 0.24, aa));
    // A broken, softly feathered scattering arc outside the main silhouette.
    float ghostDistance = distance - softness * (1.3 + (materialNoise - 0.5) * 0.25);
    float ghost = exp(-pow(ghostDistance / (softness * 0.12 + aa), 2.0));
    ghost *= pow(max(-direction.x, 0.0), 3.0) * (0.08 + lower * 0.22);
    float atmosphere = exp(-max(distance, 0.0) / (softness * 2.0)) * outside * 0.035;
    float activity = mix(1.0, smoothstep(0.24, 0.59, v_uv.x), clamp(ubuf.quiet_area, 0.0, 1.0));
    float crescent = pow(max(-direction.x, 0.0), 0.6);
    vec3 illumination = ubuf.apricot * (haze * 0.65 + rim * (0.6 + lower) * crescent + inner * 0.08 + ghost + atmosphere)
                      + ubuf.ivory * core * (0.2 * crescent + primary * 1.75);
    vec3 color = ubuf.background + illumination * activity * max(ubuf.glow, 0.0);
    color += (backgroundHash(floor(v_uv * res), ubuf.seed) - 0.5) * max(ubuf.grain, 0.0);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
