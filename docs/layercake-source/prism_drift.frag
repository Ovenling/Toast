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
    float rib_count;
    float angle;
    float bend;
    float refraction;
    float dispersion;
    float glow;
    float quiet_area;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 background;
    vec3 indigo;
    vec3 violet;
    vec3 apricot;
} ubuf;

vec3 lightField(vec2 p, float t) {
    vec2 w0 = (p - vec2(0.88 + sin(t * 0.4) * 0.08, 0.13)) * vec2(2.8, 8.0);
    vec2 w1 = (p - vec2(0.83, 0.80 + cos(t * 0.3) * 0.06)) * vec2(3.0, 7.0);
    vec2 b = (p - vec2(0.66, 0.47 + sin(t * 0.5) * 0.09)) * vec2(3.0, 7.0);
    float warm = exp(-dot(w0, w0)) + exp(-dot(w1, w1));
    float blue = exp(-dot(b, b));
    float flash = exp(-dot(w0 * 1.8, w0 * 1.8)) + exp(-dot(w1 * 1.8, w1 * 1.8))
                + exp(-dot(b * 1.8, b * 1.8));
    vec3 pearl = mix(ubuf.apricot, ubuf.indigo, 0.5);
    pearl = mix(pearl, vec3(max(max(pearl.r, pearl.g), pearl.b)), 0.65);
    return ubuf.indigo * (0.30 + blue * 3.8) + ubuf.apricot * warm * 1.3
         + ubuf.violet * (0.12 + blue * 0.25) + pearl * flash * 2.0;
}
void main() {
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    vec2 res = max(ubuf.layercake_resolution, vec2(1));
    vec2 p = (v_uv - 0.5) * vec2(res.x / res.y, 1);
    float a = radians(ubuf.angle);
    p = mat2(cos(a), -sin(a), sin(a), cos(a)) * p;
    p.x += ubuf.bend * sin(p.y * 2.5 + t * 0.12) * 0.18
         - ubuf.bend * pow(max(p.y, 0.0), 2.0) * 0.5;
    float phase = p.x * max(ubuf.rib_count, 1.0) * 3.14159265 + t * 0.15;
    float rib = floor(phase / 6.2831853);
    float variation = backgroundHash(vec2(rib, 0), ubuf.seed);
    float normal = sin(phase);
    vec2 refracted = v_uv + vec2(normal * ubuf.refraction * 0.18,
                      cos(phase) * ubuf.refraction * 0.13 + (variation - 0.5) * 0.60);
    float shift = max(ubuf.dispersion, 0.0) * 0.06;
    vec3 glass = vec3(lightField(refracted + vec2(shift, 0), t).r,
                      lightField(refracted, t).g,
                      lightField(refracted - vec2(shift, 0), t).b);
    // Broad convex faces carry light; narrow paired glints define the glass.
    float face = 0.40 + 0.60 * pow(0.5 + 0.5 * cos(phase - 0.65), 2.0);
    glass *= face;
    float edge = pow(0.5 + 0.5 * cos(phase + 0.30), 120.0);
    float secondEdge = pow(0.5 + 0.5 * cos(phase - 0.15), 160.0);
    vec3 edgeColor = mix(ubuf.indigo * 2.0, ubuf.apricot, 0.5 + 0.5 * sin(phase * 0.08 + p.y * 3.0));
    glass += (edge * edgeColor + secondEdge * ubuf.violet * 0.45)
           * (0.40 + max(ubuf.dispersion, 0.0) * 1.5);
    float activity = mix(1.0, smoothstep(0.23, 0.64, v_uv.x), clamp(ubuf.quiet_area, 0.0, 1.0));
    vec3 color = ubuf.background + (1.0 - exp(-glass * max(ubuf.glow, 0.0) * 1.5)) * activity;
    color += (backgroundHash(floor(v_uv * res), ubuf.seed) - 0.5) * max(ubuf.grain, 0.0);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
