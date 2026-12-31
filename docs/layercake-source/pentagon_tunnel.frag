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
    float center_x;
    float center_y;
    float rotation;
    float spacing;
    float glow;
    float vignette;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 background;
    vec3 band;
    vec3 blue;
} ubuf;

void main() {
    vec2 res = max(ubuf.layercake_resolution, vec2(1));
    vec2 p = (v_uv - vec2(ubuf.center_x, ubuf.center_y)) * vec2(res.x / res.y, 1);
    float angle = radians(ubuf.rotation);
    p = mat2(cos(angle), -sin(angle), sin(angle), cos(angle)) * p;
    // Half-plane gauge of a regular pentagon, with an upward apex. Its
    // isolines have exactly five straight sides at every tunnel depth.
    float radius = 0.0;
    float facet = 1.0;
    for (int i = 0; i < 5; ++i) {
        float a = -0.9424778 + float(i) * 1.2566371;
        float plane = dot(p, vec2(cos(a), sin(a))) / 0.809017;
        if (plane > radius) {
            radius = plane;
            facet = 0.82 + 0.18 * cos(a + 1.8);
        }
    }
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    // Translation in logarithmic radius makes every ring expand at the
    // same relative rate, without spawning geometry or changing its clock.
    float phase = log(max(radius, 0.0001) / 0.055) / max(ubuf.spacing, 0.025) - t;
    float aa = max(fwidth(phase), 0.001);
    float cycle = fract(phase);
    float bright = smoothstep(0.0, aa, cycle) - smoothstep(0.5, 0.5 + aa, cycle);
    // Fade subpixel distant rings rather than allowing a flashing center.
    float visible = smoothstep(0.045, 0.11, radius) * (1.0 - smoothstep(0.35, 1.0, aa));
    bright = mix(0.5, bright, visible);
    facet = mix(1.0, facet, smoothstep(0.06, 0.12, radius));
    vec3 color = mix(ubuf.background, ubuf.band * facet, bright);
    float atmosphere = exp(-radius * 4.3) * max(ubuf.glow, 0.0);
    color += ubuf.blue * atmosphere;
    float edge = smoothstep(0.25, 1.1, length(p));
    color *= 1.0 - clamp(ubuf.vignette, 0.0, 1.0) * edge;
    color += (backgroundHash(floor(v_uv * res), ubuf.seed) - 0.5) * max(ubuf.grain, 0.0);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
