#version 440
layout(location = 0) in vec2 v_uv;
layout(location = 0) out vec4 fragColor;
layout(std140, binding = 0) uniform buf {
    mat4 qt_Matrix;
    float qt_Opacity;
    float layercake_time;
    vec2 layercake_resolution;
    float position_x;
    float position_y;
    float radius;
    float softness;
    float intensity;
    float drift;
    float angle;
    float stretch;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 background;
    vec3 warm;
    vec3 cool;
    vec3 blue;
} ubuf;

float hash(vec2 p) {
    p = fract((p + ubuf.seed * 0.73) * vec2(123.34, 345.45));
    p += dot(p, p + 34.345);
    return fract(p.x * p.y);
}
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x),
               mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}
void main() {
    float t = (ubuf.layercake_time + ubuf.time_offset) * ubuf.speed;
    float aspect = ubuf.layercake_resolution.x / max(ubuf.layercake_resolution.y, 1.0);
    vec2 drift = vec2(sin(t * 0.63), cos(t * 0.47) - 1.0) * ubuf.drift * 0.22;
    vec2 p = (v_uv - vec2(ubuf.position_x, ubuf.position_y) - drift) * vec2(aspect, 1);
    float a = radians(ubuf.angle);
    p = mat2(cos(a), -sin(a), sin(a), cos(a)) * p;
    p /= max(ubuf.radius, 0.001);
    p.x /= max(ubuf.stretch, 0.05);
    float soft = max(ubuf.softness, 0.02);
    float warp = (noise(p * 2.4 + vec2(t * 0.06, -t * 0.04)) - 0.5) * 0.06;
    float curve = p.y + p.x * p.x * 0.40 + warp;
    float envelope = exp(-p.x * p.x * 2.8);
    float ridge = exp(-curve * curve / (0.003 + soft * 0.012)) * envelope;
    float bloom = exp(-curve * curve / (0.06 + soft * 0.18)) * envelope;
    float pool = exp(-dot(p * vec2(0.9, 1.1), p * vec2(0.9, 1.1)) * 0.85);
    vec2 bp = (v_uv - vec2(ubuf.position_x - 0.27, ubuf.position_y - 0.29)) * vec2(aspect, 1);
    float blue = exp(-dot(bp, bp) / max(ubuf.radius * ubuf.radius * 0.45, 0.0001));
    vec3 color = ubuf.background;
    color += ubuf.cool * (pool * 0.42 + bloom * 0.75) * (1.0 - ridge * 0.85) * ubuf.intensity;
    color += ubuf.blue * blue * (0.5 + noise(bp * 10.0 + t * 0.03)) * 0.75 * ubuf.intensity;
    color += ubuf.warm * (ridge * 1.20 + bloom * 0.48) * ubuf.intensity;
    // Static, pixel-sized grain remains reproducible when seeking or pausing.
    float grain = hash(floor(v_uv * ubuf.layercake_resolution)) - 0.5;
    color += grain * max(ubuf.grain, 0.0) * (0.25 + sqrt(max(max(color.r, color.g), color.b)));
    color = max(color, vec3(0));
    fragColor = vec4(color, 1.0) * ubuf.qt_Opacity;
}
