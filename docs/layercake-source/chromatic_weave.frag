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
    float warp;
    float interference;
    float angle;
    float line_width;
    float glow;
    float quiet_area;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 background;
    vec3 teal;
    vec3 violet;
    vec3 amber;
} ubuf;

// Integrate a soft thread over the pixel footprint. Keep the glow separate
// from the core so highlights can bloom without making every thread thick.
vec2 thread(float phase) {
    float distance = abs(fract(phase) - 0.5);
    float aa = max(fwidth(phase), 0.0001);
    float width = clamp(ubuf.line_width, 0.001, 0.45);
    float core = exp(-pow(distance / max(width, aa * 0.55), 2.0));
    float halo = exp(-distance / (width * 5.0 + aa));
    float unresolved = smoothstep(0.25, 0.75, aa);
    return mix(vec2(core, halo), vec2(min(width * 1.77245, 1.0),
                min(width * 10.0, 1.0)), unresolved);
}
void main() {
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    vec2 res = max(ubuf.layercake_resolution, vec2(1));
    float aspect = res.x / res.y;
    vec2 p = (v_uv - 0.5) * vec2(aspect, 1);
    float angle = radians(ubuf.angle);
    p = mat2(cos(angle), -sin(angle), sin(angle), cos(angle)) * p;
    float seedPhase = (backgroundHash(vec2(0), ubuf.seed) - 0.5) * 0.6;
    float y = p.y + 0.5;
    // One broad S bend, with a gentle lateral variation. The secondary
    // field follows the same flow rather than cutting a regular lattice.
    float flow = sin(y * (6.0 + p.x * 2.0) + p.x * 2.4 - 0.6 + t * 0.18) * 0.65
               + sin(y * 3.4 - p.x * 1.4 + 0.5 + seedPhase - t * 0.12) * 0.10;
    float bend = ubuf.warp / (1.0 + abs(ubuf.warp) * 0.7);
    float u = p.x - flow * bend;
    float frequency = max(ubuf.density, 1.0) * 1.35 / max(aspect, 0.01);
    float phase = u * frequency + t * 0.10;
    float secondU = u + ubuf.interference *
        (sin(y * 6.8 - p.x * 2.2 + t * 0.13) * 0.055 + p.y * 0.025);
    vec2 a = thread(phase), b = thread(secondU * frequency + t * 0.10);

    // The color ribbons follow a slower bend than the individual filaments.
    // Their offset lets a violet ribbon emerge just beyond each warm flare.
    float band = p.x / aspect - 0.11 * sin((y - 0.18) * 6.2831853 + t * 0.12);
    float spectral = exp(-pow(sin((band - 0.12) * 11.6 + seedPhase * 0.3) / 0.65, 2.0));
    vec3 cool = mix(ubuf.teal, ubuf.violet, spectral);
    float warm = exp(-pow(sin((band - 0.04) * 11.6 + seedPhase * 0.3) / 0.45, 2.0));
    warm *= clamp(ubuf.interference, 0.0, 1.0);
    vec3 warmCore = mix(ubuf.amber, vec3(1.0), 0.24);
    float warmHaze = exp(-pow(sin((band - 0.04) * 11.6 + seedPhase * 0.3) / 0.85, 2.0))
                    * clamp(ubuf.interference, 0.0, 1.0);
    float activity = mix(1.0, smoothstep(0.28, 0.70, v_uv.x), clamp(ubuf.quiet_area, 0.0, 1.0));
    float core = a.x + b.x * 0.35;
    float halos = a.y + b.y * 0.35;
    float glow = max(ubuf.glow, 0.0);
    vec3 spectrum = mix(cool, warmCore, min(warm * 1.7, 1.0));
    float strength = core * (1.1 + warm * 2.2) + halos * glow * (0.85 + warm * 1.7);
    // Tone-map intensity before applying the palette so bright orange/cyan
    // threads retain their hue rather than washing out to grey or white.
    vec3 color = ubuf.background + spectrum * (1.0 - exp(-strength * activity));
    color += (cool * glow * 0.045 + ubuf.amber * warmHaze * glow * 0.35) * activity;
    color += (backgroundHash(floor(v_uv * res), ubuf.seed) - 0.5) * max(ubuf.grain, 0.0);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
