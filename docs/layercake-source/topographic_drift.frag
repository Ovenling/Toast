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
    float density;
    float line_width;
    float drift;
    float glow;
    float speed;
    float time_offset;
    float seed;
    float grain;
    vec3 background;
    vec3 teal;
    vec3 cyan;
} ubuf;

// Reference defaults: density 22, line_width 0.75 px, drift 0.10,
// glow 1, speed 0.16, time_offset 0, seed 41, grain 0.015;
// background (0.035,0.047,0.055), teal (0.14,0.28,0.32),
// cyan (0.19,0.65,0.80). Coordinates and widths use the image height.
float hill(vec2 p, vec2 center, vec2 extent, float rotation) {
    vec2 q = p - center;
    float c = cos(rotation), s = sin(rotation);
    q = mat2(c, -s, s, c) * q;
    q /= extent;
    // A broad shoulder breaks circular symmetry without creating tiny islands.
    // Zero at the summit, so the organic shoulders do not displace the three
    // reference centers. The lower shoulder folds into a soft bean shape.
    q.x += 0.08 * sin(q.y * 2.4)
         + 0.24 * q.y * q.y / (1.0 + dot(q, q)) * smoothstep(0.0, 0.7, q.y);
    q.y += 0.045 * sin(q.x * 2.7);
    return exp(-dot(q, q));
}

void main() {
    vec2 res = max(ubuf.layercake_resolution, vec2(1.0));
    vec2 metric = vec2(res.x / res.y, 1.0);
    vec2 p = v_uv * metric;
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    float seed = ubuf.seed;
    float seedPhase = backgroundHash(vec2(17.0, 53.0), seed) * 6.2831853;
    float motion = clamp(ubuf.drift, 0.0, 0.5);
    vec2 wander = motion * 0.16 * vec2(sin(t * 0.31), sin(t * 0.23 + 1.1));
    vec2 warp = vec2(backgroundFbm(p * 3.2 + wander, seed),
                     backgroundFbm(p * 3.2 + vec2(13.7, 8.1) - wander, seed + 7.0));
    p += (warp - 0.5) * 0.13;
    p += motion * 0.07 * vec2(sin(p.y * 5.5 + t * 0.27 + seedPhase),
                              cos(p.x * 4.2 - t * 0.21 + seedPhase));

    // Three separate broad hills, with sparse low contours crossing the calm
    // central basin. There is no radial phase transport or camera push-in.
    vec2 offsetA = motion * 0.09 * vec2(sin(t * 0.29), cos(t * 0.19) - 1.0);
    vec2 offsetB = motion * 0.09 * vec2(cos(t * 0.21) - 1.0, sin(t * 0.25));
    vec2 offsetC = motion * 0.09 * vec2(sin(t * 0.17), cos(t * 0.31) - 1.0);
    float a = hill(p, vec2(0.17, 0.18) * metric + offsetA, vec2(0.36, 0.27), -0.12);
    float b = hill(p, vec2(0.90, 0.43) * metric + offsetB, vec2(0.29, 0.36), 0.27);
    float c = hill(p, vec2(0.36, 0.88) * metric + offsetC, vec2(0.44, 0.23), 0.25);
    float height = a + b * 1.02 + c * 0.96;
    float density = clamp(ubuf.density, 2.0, 80.0);
    // Leave a generous quiet interior at the summit, and broader spaces
    // between contours than a literal density count would produce.
    float phase = height * density * 0.75;
    float nearest = abs(fract(phase + 0.5) - 0.5);
    float footprint = max(fwidth(phase), 0.0001);
    float distancePx = nearest / footprint;
    float halfWidth = clamp(ubuf.line_width, 0.25, 4.0) * 0.5;
    float line = clamp(halfWidth + 0.5 - distancePx, 0.0, 1.0);
    float resolved = 1.0 - smoothstep(0.35, 0.8, footprint);
    // Fade the zero-level contour instead of outlining flat empty regions.
    float visible = smoothstep(0.012, 0.055, height) * resolved;

    float texture = backgroundFbm(v_uv * metric * 7.0, seed + 19.0);
    float shade = 0.65 + texture * 0.6;
    // A narrow elevation ribbon slowly travels over the fixed hills. Its
    // local intensity varies, leaving long muted stretches between accents.
    float highlightHeight = 0.43 + 0.12 * sin(t * 0.29 + seedPhase);
    float ribbonDistance = (height - highlightHeight) / 0.045;
    float ribbon = exp(-ribbonDistance * ribbonDistance);
    float accent = ribbon * (0.65 + 0.35 * smoothstep(0.18, 0.82, warp.x));
    float accentLine = clamp(halfWidth + 0.8 - distancePx, 0.0, 1.0);
    float halo = exp(-distancePx * distancePx * 0.11);
    float glow = clamp(ubuf.glow, 0.0, 4.0);
    vec3 color = ubuf.background * (0.82 + texture * 0.25);
    // Broad blue haze fills the shoulders, with low-frequency variation
    // preserving the graphite basin between the separate hills.
    color += vec3(0.020, 0.069, 0.100) * height * shade;
    color += ubuf.teal * line * visible * shade * 0.72;
    float shoulderDistance = (height - highlightHeight) / 0.20;
    float shoulder = exp(-shoulderDistance * shoulderDistance);
    color += ubuf.cyan * shoulder * visible * glow * 0.065;
    color += ubuf.cyan * accent * visible * glow * (accentLine * 0.95 + halo * 0.05);
    // Subtle shoulder shading gives the reference's soft ridges some body.
    float terrace = 0.5 + 0.5 * sin(phase * 6.2831853 - 0.45);
    color += ubuf.teal * visible * 0.15 * terrace * smoothstep(0.06, 0.35, height);
    color += (backgroundHash(floor(v_uv * res), seed) - 0.5) * clamp(ubuf.grain, 0.0, 0.15);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
