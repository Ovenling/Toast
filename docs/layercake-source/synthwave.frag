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
    float horizon;
    float sun_x;
    float sun_y;
    float sun_radius;
    float stripe_count;
    float mountain_height;
    float grid_scale;
    float grid_width;
    float glow;
    float speed;
    float time_offset;
    float seed;
    vec3 background;
    vec3 haze;
    vec3 sun_top;
    vec3 sun_bottom;
    vec3 mountain;
    vec3 grid_pink;
    vec3 grid_blue;
} ubuf;

// Linear lattice interpolation deliberately retains angular mountain peaks.
float ridgeNoise(float x, float salt) {
    float cell = floor(x);
    return mix(backgroundHash(vec2(cell, salt), ubuf.seed),
               backgroundHash(vec2(cell + 1.0, salt), ubuf.seed), fract(x));
}

// Pixel-width lines on a projected world plane. Fade unresolved cells near
// the horizon instead of rendering high-frequency moire or temporal shimmer.
float gridLine(float coordinate, float width) {
    if (width <= 0.0) return 0.0;
    float pixel = max(fwidth(coordinate), 0.0001);
    float distance = abs(fract(coordinate - 0.5) - 0.5);
    float halfWidth = pixel * width * 0.5;
    float line = 1.0 - smoothstep(max(halfWidth - pixel * 0.5, 0.0), halfWidth + pixel * 0.5, distance);
    return line * (1.0 - smoothstep(0.08, 0.25, pixel));
}

void main() {
    vec2 res = max(ubuf.layercake_resolution, vec2(1));
    float aa = 1.0 / res.y;
    float aspect = res.x / res.y;
    float horizon = clamp(ubuf.horizon, 0.15, 0.9);
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    float glow = max(ubuf.glow, 0.0);
    vec2 sunP = (v_uv - vec2(ubuf.sun_x, ubuf.sun_y)) * vec2(aspect, 1);
    float radius = max(ubuf.sun_radius, aa);
    float sunDistance = length(sunP);
    float skyHaze = exp(-dot(sunP, sunP) / (radius * radius * 3.5)) *
        mix(0.18, 1.0, smoothstep(0.0, 0.50, v_uv.y));
    skyHaze += exp(-abs(v_uv.y - horizon) * 7.0) * 0.28;
    vec3 color = ubuf.background + ubuf.haze * skyHaze;
    float sun = 1.0 - smoothstep(radius - aa, radius + aa, sunDistance);
    float sunHeight = clamp((sunP.y + radius) / (2.0 * radius), 0.0, 1.0);
    vec3 sunColor = mix(ubuf.sun_top, ubuf.sun_bottom, smoothstep(0.0, 0.85, sunHeight));
    float stripes = clamp(floor(ubuf.stripe_count + 0.5), 0.0, 24.0);
    if (stripes > 0.0 && sunP.y > -radius * 0.06) {
        float stripe = (sunP.y / radius + 0.06) * stripes;
        float stripeAA = max(fwidth(stripe), 0.0001);
        // Cut widths increase toward the bottom of the sunset disc.
        float gap = mix(0.22, 0.42, clamp(sunP.y / radius, 0.0, 1.0));
        sun *= smoothstep(gap - stripeAA, gap + stripeAA, fract(stripe));
    }
    color = mix(color, sunColor, sun);

    float height = clamp(ubuf.mountain_height, 0.0, 0.35);
    float profile = 0.6 + 0.4 * (exp(-pow((v_uv.x - 0.2) / 0.15, 2.0)) +
                                exp(-pow((v_uv.x - 0.8) / 0.15, 2.0)));
    for (int layer = 0; layer < 2; ++layer) {
        float index = float(layer);
        float x = v_uv.x * (16.0 + index * 7.0) + index * 3.7;
        float ridge = horizon - 0.012 - height * profile * (1.0 - index * 0.25) *
            (0.24 + ridgeNoise(x, 2.0 + index) * 0.68 + ridgeNoise(x * 3.1, 6.0 + index) * 0.16);
        float land = smoothstep(ridge - aa, ridge + aa, v_uv.y);
        float depth = max(v_uv.y - ridge, 0.0);
        float facet = ridgeNoise(x * 2.0 + depth * 28.0, 10.0 + index);
        vec3 landColor = ubuf.mountain * (0.75 + index * 0.15 + facet * 0.3);
        // Fine broken slopes and lit ridgelines, fading into horizon haze.
        float slope = pow(max(1.0 - abs(fract(x * 3.0 + depth * 38.0) - 0.5) * 2.0, 0.0), 24.0);
        float rim = exp(-depth / (0.002 + aa));
        landColor += ubuf.haze * (rim * 0.32 + slope * 0.16) * exp(-depth * 28.0);
        landColor += ubuf.grid_blue * exp(-abs(v_uv.y - horizon) / 0.025) * 0.10;
        color = mix(color, landColor, land);
    }

    float floorMask = smoothstep(horizon - aa, horizon + aa, v_uv.y);
    float below = max(v_uv.y - horizon, aa * 0.5);
    float scale = clamp(ubuf.grid_scale, 0.05, 20.0);
    float z = 0.55 / below;
    float x = (v_uv.x - 0.5) * aspect * z;
    float width = clamp(ubuf.grid_width, 0.0, 8.0);
    float vertical = gridLine(x * scale * 4.0, width);
    // Only cross-lines travel, leaving the perspective vanishing point fixed.
    float horizontal = gridLine(z * scale * 2.0 + t, width);
    vec3 gridColor = mix(ubuf.grid_pink, ubuf.grid_blue,
        smoothstep(0.08, 0.65, abs(v_uv.x - 0.5)));
    vec3 floorColor = ubuf.background * 0.65;
    floorColor += ubuf.haze * exp(-abs(v_uv.x - 0.5) * 5.0) * exp(-below * 5.0) * 0.22;
    floorColor += ubuf.grid_blue * exp(-below / 0.05) * 0.20;
    float gridFade = smoothstep(0.004, 0.065, below);
    float lines = max(vertical, horizontal) * gridFade;
    floorColor += gridColor * lines * (0.8 + glow * 0.3);
    float broad = width > 0.0 ? max(gridLine(x * scale * 4.0, width + 3.0),
        gridLine(z * scale * 2.0 + t, width + 3.0)) * gridFade : 0.0;
    floorColor += gridColor * broad * glow * 0.09;
    color = mix(color, floorColor, floorMask);
    color += ubuf.grid_blue * exp(-abs(v_uv.y - horizon) / 0.004) * glow * 0.22;
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
