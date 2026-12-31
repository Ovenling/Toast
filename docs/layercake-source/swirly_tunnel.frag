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
    float swirl;
    float twist;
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
    float radius = length(p);
    vec2 direction = radius > 0.000001 ? p / radius : vec2(1.0, 0.0);
    float angle = atan(direction.y, direction.x) + radians(ubuf.rotation);
    float spacing = max(ubuf.spacing, 0.025);
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    float depth = log(max(radius, 0.0001) / 0.055) - t * spacing;
    // Whole angular windings make a continuous logarithmic spiral. The sine
    // closes across atan's branch cut even for negative/multiple windings.
    float winding = round(clamp(ubuf.swirl, -8.0, 8.0));
    float curl = angle - 1.5 * depth;
    float bend = ubuf.twist * abs(winding);
    float phase = depth / spacing + winding * angle / 6.2831853 + bend * sin(curl);
    // Differentiate the unwrapped field analytically: fwidth(phase) would
    // report an artificial high frequency at atan's branch-cut seam.
    float radialSlope = 1.0 / spacing - 1.5 * bend * cos(curl);
    float angularSlope = winding / 6.2831853 + bend * cos(curl);
    vec2 gradient = (radialSlope * p + angularSlope * vec2(-p.y, p.x))
                  / max(dot(p, p), 0.00000001);
    float aa = max(abs(dot(gradient, dFdx(p))) + abs(dot(gradient, dFdy(p))), 0.001);
    float bright = smoothstep(-3.1415927 * aa, 3.1415927 * aa, sin(6.2831853 * phase));
    float visible = smoothstep(0.025, 0.14, radius) * (1.0 - smoothstep(0.08, 0.25, aa));
    bright = mix(0.5, bright, visible);
    vec3 color = mix(ubuf.background, ubuf.band, bright);
    color += ubuf.blue * exp(-radius * 4.3) * max(ubuf.glow, 0.0);
    color *= 1.0 - clamp(ubuf.vignette, 0.0, 1.0) * smoothstep(0.25, 1.1, radius);
    color += (backgroundHash(floor(v_uv * res), ubuf.seed) - 0.5) * max(ubuf.grain, 0.0);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
