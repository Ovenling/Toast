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
    float band_width;
    float rotation;
    float glow;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 background;
    vec3 petrol;
    vec3 cyan;
    vec3 amber;
} ubuf;

// Cosine measures the angular distance without atan's branch-cut seam.
float arcLight(vec2 direction, float phase, float spread) {
    return exp((dot(direction, vec2(cos(phase), sin(phase))) - 1.0) * spread);
}

float ringLine(float radius, float target, float width, float aa) {
    return 1.0 - smoothstep(width, width + aa, abs(radius - target));
}

void orbit(inout vec3 color, vec2 p, vec2 center, float sign, float t,
           float aa, float texture, float broadRadius, float outerRadius) {
    vec2 relative = p - center;
    float radius = length(relative);
    vec2 direction = radius > 0.00001 ? relative / radius : vec2(1.0, 0.0);
    float width = clamp(ubuf.band_width, 0.015, 0.24);
    float phase = sign > 0.0 ? -0.87 : 2.67;
    phase += sign * t;
    float light = arcLight(direction, phase, 27.0);
    float secondaryPhase = (sign > 0.0 ? -0.50 : 2.15) + sign * t;
    float secondLight = arcLight(direction, secondaryPhase, 65.0);
    // A slow angular interruption makes the rotation readable even with glow
    // disabled. The textured rings retain their fixed radius and broad shape.
    float gap = arcLight(direction, phase + sign * 1.65, 140.0);
    float visibility = 1.0 - 0.82 * gap;
    float band = smoothstep(broadRadius - width - aa, broadRadius - width, radius)
               * (1.0 - smoothstep(broadRadius, broadRadius + aa, radius));
    float outerBand = smoothstep(outerRadius - width * 0.72 - aa,
                                outerRadius - width * 0.72, radius)
                    * (1.0 - smoothstep(outerRadius, outerRadius + aa, radius));
    if (sign < 0.0) {
        band = smoothstep(broadRadius - aa, broadRadius, radius)
             * (1.0 - smoothstep(broadRadius + width * 0.91,
                                 broadRadius + width * 0.91 + aa, radius));
        outerBand = 0.0;
    }
    float material = clamp(0.80 + 0.35 * (texture - 0.5), 0.55, 1.05);
    vec3 bandColor = ubuf.petrol * material * (0.75 + 0.50 * light);
    float radialShine = exp(-abs(radius - broadRadius) * 24.0);
    bandColor += ubuf.cyan * (0.13 * light + 0.31 * light * radialShine);
    color = mix(color, bandColor, band * visibility);
    vec3 outerColor = ubuf.petrol * material * (0.73 + 0.59 * light);
    outerColor += ubuf.cyan * 0.12 * light
                * exp(-abs(radius - outerRadius) * 20.0);
    color = mix(color, outerColor,
                outerBand * visibility);

    float glow = clamp(ubuf.glow, 0.0, 4.0);
    float cyanEdge = ringLine(radius, broadRadius, 0.00055, aa);
    float outerEdge = ringLine(radius, outerRadius + 0.052, 0.00045, aa);
    float amberRadius = sign > 0.0 ? mix(broadRadius, outerRadius, 0.43)
                                  : broadRadius + width + 0.065;
    float amberEdge = ringLine(radius, amberRadius, 0.00042, aa);
    float amberPhase = (sign > 0.0 ? -0.90 : 2.40) + sign * t;
    float amberLight = arcLight(direction, amberPhase, 46.0);
    color += ubuf.cyan * cyanEdge * (0.22 + glow * 1.10 * light) * visibility;
    color += ubuf.cyan * outerEdge * (0.13 + glow * 1.20 * secondLight) * visibility;
    color += ubuf.amber * amberEdge * (0.21 + glow * 1.65 * amberLight) * visibility;
    // Small localized halos, not a bloom across the quiet center.
    color += ubuf.cyan * exp(-abs(radius - broadRadius) * 74.0)
           * light * glow * 0.32 * visibility;
    color += ubuf.cyan * exp(-abs(radius - outerRadius - 0.052) * 100.0)
           * secondLight * glow * 0.22 * visibility;
    color += ubuf.amber * exp(-abs(radius - amberRadius) * 96.0)
           * amberLight * glow * 0.23 * visibility;
    if (sign < 0.0) {
        float innerEdge = ringLine(radius, broadRadius - 0.11, 0.00040, aa);
        float innerAmber = ringLine(radius, broadRadius - 0.19, 0.00035, aa);
        color += ubuf.cyan * innerEdge * (0.10 + 0.14 * secondLight * glow) * visibility;
        color += ubuf.amber * innerAmber * (0.10 + 0.14 * amberLight * glow) * visibility;
    }
}

void main() {
    vec2 res = max(ubuf.layercake_resolution, vec2(1.0));
    float aspect = res.x / res.y;
    vec2 p = (v_uv - 0.5) * vec2(aspect, 1.0);
    float angle = radians(ubuf.rotation);
    p = mat2(cos(angle), -sin(angle), sin(angle), cos(angle)) * p;
    p += vec2(aspect * 0.5, 0.5);
    float aa = max(length(fwidth(p)), 0.0001);
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    // Noise is stationary: pause and reverse seeking never shimmer the grain.
    float texture = 0.82 * backgroundFbm(p * 350.0, ubuf.seed)
                  + 0.18 * backgroundNoise(p * 830.0, ubuf.seed + 13.0);
    float graphite = backgroundFbm(p * 65.0, ubuf.seed + 7.0);
    vec3 color = ubuf.background * (0.83 + 0.30 * graphite);
    orbit(color, p, vec2(-0.075 * aspect, 1.20), 1.0, t,
          aa, texture, 0.69, 0.96);
    orbit(color, p, vec2(1.07 * aspect, -0.45), -1.0, t,
          aa, texture, 0.85, 1.045);
    color += (backgroundHash(floor(v_uv * res), ubuf.seed) - 0.5)
           * clamp(ubuf.grain, 0.0, 0.25);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
