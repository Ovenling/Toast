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
    float fold_scale;
    float flow_angle;
    float warp;
    float sheen;
    float sharpness;
    float light_angle;
    float quiet_area;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 background;
    vec3 petrol;
    vec3 sea_glass;
} ubuf;

float foldCurve(float x, int layer, float t) {
    float phase = float(layer) * 1.9;
    // Each sheet breathes and bends around a different moving crest.
    // There is no time-dependent translation or rotation of the whole image.
    float crestShift = (sin(t * 0.85 + phase) - sin(phase)) * 0.045;
    float wave = (sin(t * 1.1 + phase) - sin(phase)) * 0.035;
    float bendX = x + crestShift * exp(-pow((x - 0.62) / 0.36, 2.0));
    float y;
    if (layer == 0)
        y = 0.67 - 0.07 * exp(-pow((bendX - 0.43) / 0.19, 2.0))
          - 0.35 * smoothstep(0.52, 1.08, x);
    else if (layer == 1)
        y = 0.79 - 0.16 * exp(-pow((bendX - 0.51) / 0.22, 2.0))
          - 0.30 * smoothstep(0.74, 1.08, x);
    else
        y = 1.03 - 0.30 * exp(-pow((bendX - 0.62) / 0.28, 2.0))
          - 0.51 * smoothstep(0.70, 1.15, x);
    y += wave * sin(x * 5.0 + phase);
    y += (sin(x * 8.0 - t * 1.25 + phase) - sin(x * 8.0 + phase))
       * (0.018 + max(ubuf.warp, 0.0) * 0.045) * smoothstep(0.12, 0.72, x);
    y += (backgroundFbm(vec2(x * 3.0, float(layer) * 4.0 + t * 0.4), ubuf.seed) - 0.5)
       * ubuf.warp * 0.07;
    return y;
}
float hangingAt(float y, float t) {
    float breath = sin(t * 0.9) * 0.045;
    return 0.91 - (0.24 + breath) * smoothstep(0.10, 0.66, y)
         + sin(y * 7.0 + t * 0.8) * 0.025
         + (sin(y * 12.0 - t * 1.15) - sin(y * 12.0)) * 0.023;
}
void main() {
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    vec2 res = max(ubuf.layercake_resolution, vec2(1));
    float aspect = res.x / res.y;
    vec2 p = (v_uv - vec2(0.58, 0.60)) * vec2(aspect, 1);
    float a = radians(ubuf.flow_angle + 25.0);
    p = mat2(cos(a), -sin(a), sin(a), cos(a)) * p;
    vec2 q = p / vec2(aspect, 1) + vec2(0.58, 0.60);
    // Scale the draped surface about its focal point, preserving broad folds.
    q = (q - vec2(0.65, 0.64)) * max(ubuf.fold_scale, 0.01) / 1.4 + vec2(0.65, 0.64);
    float aa = 1.5 / res.y;
    float coreWidth = max(0.0028 * sqrt(32.0 / max(ubuf.sharpness, 1.0)), aa);
    float lightAngle = radians(ubuf.light_angle);
    vec3 light = normalize(vec3(cos(lightAngle), sin(lightAngle), 0.9));
    vec3 halfVector = normalize(light + vec3(0, 0, 1));
    vec3 color = ubuf.background;
    for (int i = 0; i < 3; ++i) {
        float curve = foldCurve(q.x, i, t);
        float slope = (foldCurve(q.x + 0.002, i, t) - curve) / 0.002;
        float d = (q.y - curve) / sqrt(1.0 + slope * slope);
        float upper = exp(-max(-d, 0.0) / 0.045);
        float lower = exp(-max(d, 0.0) / 0.10);
        float body = upper * lower;
        float lobe = exp(-pow((q.x - (0.54 + float(i) * 0.12 + sin(t * 0.7 + float(i)) * 0.1)) / 0.33, 2.0));
        float rollWidth = 0.085 * (1.0 + 0.2 * sin(t * 0.95 + float(i) * 2.1));
        float elevation = exp(-pow(d / rollWidth, 2.0)) * 0.10;
        float derivative = -2.0 * d * elevation / (rollWidth * rollWidth);
        vec3 normal = normalize(vec3(derivative * slope / aspect, -derivative, 1));
        float lighting = 0.25 + 0.75 * max(dot(normal, light), 0.0);
        vec3 tangent = normalize(vec3(1, slope / aspect, 0));
        vec3 reflected = halfVector - tangent * dot(halfVector, tangent);
        reflected /= max(length(reflected), 0.0001);
        float specular = pow(max(dot(normal, reflected), 0.0), max(ubuf.sharpness, 1.0));
        float rim = exp(-pow(d / coreWidth, 2.0));
        // Dark rolled undersides separate the sheets at their intersections.
        float variation = 0.70 + backgroundFbm(q * 5.0 + vec2(t * 0.06, float(i)), ubuf.seed) * 0.60;
        vec3 material = ubuf.background + ubuf.petrol * body * (0.35 + lighting * 0.65);
        material *= 1.0 - exp(-abs(d - 0.045) / 0.025) * 0.55;
        material += ubuf.sea_glass * (rim * 0.18 + specular * 1.4) * max(ubuf.sheen, 0.0)
                  * (0.55 + lobe * 0.65) * variation;
        color = mix(color, material, body * 0.90);
    }
    // A hanging fold sweeps down from the upper-right into the lower drape.
    float upright = hangingAt(q.y, t);
    float dx = (q.x - upright) * aspect;
    float hanging = 1.0 - smoothstep(0.38, 0.65, q.y);
    float body = exp(-abs(dx) / 0.11) * hanging;
    float dxSlope = (hangingAt(q.y + 0.002, t) - upright) / 0.002;
    float roll = exp(-pow(dx / 0.13, 2.0)) * 0.15;
    float derivative = -2.0 * dx * roll / (0.13 * 0.13);
    vec3 normal = normalize(vec3(-derivative, derivative * dxSlope, 1));
    vec3 tangent = normalize(vec3(dxSlope, 1, 0));
    vec3 reflected = halfVector - tangent * dot(halfVector, tangent);
    reflected /= max(length(reflected), 0.0001);
    float highlight = pow(max(dot(normal, reflected), 0.0), max(ubuf.sharpness, 1.0)) * 1.1
                    + exp(-pow(dx / (coreWidth * 1.3), 2.0)) * 0.15;
    color += ubuf.petrol * body * 0.65
           + ubuf.sea_glass * highlight * max(ubuf.sheen, 0.0) * body * 1.15;
    float secondary = exp(-pow((dx + 0.15) / 0.07, 2.0)) * hanging;
    color += ubuf.petrol * secondary * 0.9;
    float activity = max(smoothstep(0.26, 0.85, v_uv.x), smoothstep(0.52, 0.78, v_uv.y));
    activity = mix(1.0, activity, clamp(ubuf.quiet_area, 0.0, 1.0));
    color = mix(ubuf.background, color, activity);
    color += (backgroundHash(floor(v_uv * res), ubuf.seed) - 0.5) * max(ubuf.grain, 0.0);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
