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
    float scale;
    float drift;
    float edge_width;
    float glow;
    float grain;
    float speed;
    float time_offset;
    float seed;
    vec3 background;
    vec3 plum;
    vec3 coral;
    vec3 gold;
} ubuf;

float square(float x) { return x * x; }

float softUnion(float a, float b, float softness) {
    float k = max(softness, 0.0001);
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float ellipseDistance(vec2 p, vec2 center, vec2 radii) {
    vec2 q = p - center;
    vec2 r = max(radii, vec2(0.001));
    vec2 normalized = q / r;
    // A smooth implicit field has no singular center/medial approximation.
    // Only its zero contour needs to be distance-like for antialiasing.
    return (sqrt(dot(normalized, normalized) + 0.000001) - 1.0) * min(r.x, r.y);
}

float neckDistance(vec2 p, vec2 a, vec2 b, float ra, float rb) {
    vec2 ab = b - a;
    float h = clamp(dot(p - a, ab) / max(dot(ab, ab), 0.000001), 0.0, 1.0);
    return length(p - a - ab * h) - mix(ra, rb, h);
}

void main() {
    vec2 res = max(ubuf.layercake_resolution, vec2(1.0));
    float aspect = res.x / res.y;
    float scale = clamp(ubuf.scale, 0.25, 4.0);
    vec2 p = (v_uv - 0.5) * vec2(aspect, 1.0) / scale;
    // The field is measured in canvas-height units. Its edge anchors follow
    // the canvas width, keeping a quiet center on portrait and wide canvases.
    float horizontal = aspect / 1.7777778;
    vec2 shapeScale = vec2(horizontal, 1.0);
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    float phase = (ubuf.seed - 43.0) * 0.173;
    float drift = clamp(ubuf.drift, 0.0, 0.4);
    vec2 leftMotion = drift * 0.23 * vec2(sin(t * 0.57 + phase), sin(t * 0.43 + phase));
    vec2 rightMotion = drift * 0.21 * vec2(sin(t * 0.49 + phase), sin(t * 0.61 + phase));
    vec2 lowerMotion = drift * 0.20 * vec2(sin(t * 0.41 + phase), sin(t * 0.37 + phase));
    // Low-frequency advection rounds the silhouettes without turning them
    // into noisy outlines. Every animated quantity uses the same frozen t.
    vec2 q = p;
    q += vec2(0.009 * sin(p.y * 9.0 + t * 0.19 + phase),
              0.012 * sin(p.x * 7.0 - t * 0.17 + phase));

    vec2 l = q - leftMotion * shapeScale;
    float left = ellipseDistance(l, vec2(-0.73, -0.43) * shapeScale,
                                vec2(0.465, 0.34) * shapeScale);
    left = softUnion(left, ellipseDistance(l, vec2(-0.65, -0.065) * shapeScale,
                                          vec2(0.405, 0.32) * shapeScale), 0.18);
    vec2 leftTip = vec2(0.013, -0.115) * shapeScale;
    leftTip += drift * vec2(0.28 * sin(t * 0.69 + phase), 0.12 * sin(t * 0.83 + phase)) * shapeScale;
    left = softUnion(left, neckDistance(l, vec2(-0.37, -0.15) * shapeScale,
                                      leftTip, 0.058, 0.028), 0.10);
    left = softUnion(left, ellipseDistance(l, leftTip, vec2(0.067, 0.056) * shapeScale), 0.045);

    vec2 r = q - rightMotion * shapeScale;
    float right = ellipseDistance(r, vec2(0.645, -0.445) * shapeScale,
                                 vec2(0.385, 0.315) * shapeScale);
    right = softUnion(right, ellipseDistance(r, vec2(0.565, -0.24) * shapeScale,
                                            vec2(0.24, 0.155) * shapeScale), 0.14);
    vec2 rightTip = vec2(0.181, -0.112) * shapeScale;
    rightTip += drift * vec2(-0.46 * sin(t * 0.73 + phase), 0.17 * sin(t * 0.91 + phase)) * shapeScale;
    // The neck breathes down to a fine thread while the droplet drifts away;
    // a smooth union gives a continuous merge and a natural separation.
    float thread = max(0.002, 0.023 - drift * 0.17 * sin(t * 0.73 + phase));
    right = softUnion(right, neckDistance(r, vec2(0.355, -0.19) * shapeScale,
                                        vec2(0.235, -0.13) * shapeScale, 0.029, thread), 0.035);
    right = softUnion(right, ellipseDistance(r, rightTip, vec2(0.069, 0.048) * shapeScale), 0.030);

    vec2 b = q - lowerMotion * shapeScale;
    float bx = b.x / max(horizontal, 0.0001);
    float rise = clamp((bx - 0.29) / 0.55, 0.0, 1.0);
    float shoulder = exp(clamp((bx + 0.35) * 9.0, -30.0, 30.0));
    float lowerBoundary = 0.26 + 0.40 / (1.0 + shoulder)
                        - 0.275 * rise * rise * (3.0 - 2.0 * rise);
    lowerBoundary += 0.008 * sin(bx * 5.0 + t * 0.23 + phase);
    float lowerSlope = -3.60 * shoulder / square(1.0 + shoulder)
                     - 3.0 * rise * (1.0 - rise)
                     + 0.040 * cos(bx * 5.0 + t * 0.23 + phase);
    // One continuous flowing boundary avoids an accidental saddle between
    // intersecting lower ellipses. This mass continues beyond the bottom.
    float lower = (lowerBoundary - b.y)
                / sqrt(1.0 + square(lowerSlope / max(horizontal, 0.0001)));
    float d = softUnion(softUnion(left, right, 0.035), lower, 0.04);
    float aa = clamp(fwidth(d), 0.0002, 0.025);
    float body = 1.0 - smoothstep(-aa, aa, d);
    float depth = max(-d, 0.0);

    vec2 coordinateStep = vec2(dFdx(p.x), dFdy(p.y));
    vec2 gradient = vec2(dFdx(d), dFdy(d)) * sign(coordinateStep)
                  / max(abs(coordinateStep), vec2(0.000001));
    vec2 normal = gradient / sqrt(dot(gradient, gradient) + 0.0001);
    vec2 illumination = mix(vec2(0.55, 0.83), vec2(-0.65, 0.75), smoothstep(0.08, 0.38, q.x));
    illumination = mix(illumination, vec2(-0.15, -1.0), smoothstep(0.08, 0.28, q.y));
    illumination /= sqrt(dot(illumination, illumination) + 0.0001);
    float facing = clamp(0.5 + 0.5 * dot(normal, illumination), 0.0, 1.0);
    float light = 0.30 + 0.70 * facing;
    float currents = backgroundFbm(q * vec2(4.1, 5.2) + vec2(t * 0.024, -t * 0.019), ubuf.seed);
    light *= 0.87 + 0.13 * currents;
    // Contour normals shade only the narrow skin. Normalizing a derivative
    // deep inside a union would expose its harmless medial ridges as seams.
    float contourOnly = 1.0 - smoothstep(0.001, 0.009, depth);
    float leftExposure = 0.30 + 0.62 * max(smoothstep(-0.65, -0.27, q.x), smoothstep(-0.12, 0.22, q.y));
    float rightExposure = 0.30 + 0.62 * max(1.0 - smoothstep(0.32, 0.75, q.x), smoothstep(-0.35, -0.12, q.y));
    float exposure = mix(leftExposure, rightExposure, smoothstep(0.08, 0.30, q.x));
    exposure = mix(exposure, 0.38 + 0.54 * smoothstep(-0.30, 0.52, bx), smoothstep(0.12, 0.30, q.y));
    float skinLight = mix(exposure, light, contourOnly);
    // Narrow necks keep a dark translucent core instead of letting the broad
    // lobe shoulder cover their entire cross-section with salmon light.
    float neckMask = exp(-square((q.y + 0.12) / 0.105))
                   * (1.0 - smoothstep(0.24, 0.49, abs(q.x)));
    float thermalDepth = depth / mix(1.0, 0.20, neckMask);
    float hotSkin = exp(-square(thermalDepth / 0.115)) * skinLight;
    vec3 interior = ubuf.plum * (0.40 + 0.48 * currents);
    interior = mix(interior, ubuf.coral, clamp(hotSkin, 0.0, 0.96));
    interior += ubuf.gold * exp(-square((thermalDepth - 0.026) / 0.038)) * skinLight * 0.21;
    // Broad flowing shading inside the lower mass resembles translucent
    // molten folds, while the central void stays dark and spacious.
    float fold = exp(-square((b.y - lowerBoundary - 0.12
                         - 0.025 * sin(bx * 4.0 + t * 0.11)) / 0.043));
    float lowerWeight = 1.0 - smoothstep(0.0, 0.055, lower - min(left, right));
    interior = mix(interior, ubuf.coral, fold * lowerWeight * 0.37);

    float glow = clamp(ubuf.glow, 0.0, 4.0);
    float width = clamp(ubuf.edge_width, 0.001, 0.08);
    float exterior = max(d, 0.0);
    vec3 color = ubuf.background;
    color += ubuf.coral * exp(-exterior / 0.066) * (0.075 + 0.055 * light) * glow;
    color += ubuf.gold * exp(-exterior / 0.016) * 0.060 * light * glow;
    color = mix(color, interior, body);
    float rim = exp(-abs(d) / max(width * 0.18, aa * 0.75));
    float ember = exp(-abs(d + width * 0.48) / max(width * 0.80, aa));
    float rimLight = (0.12 + 0.88 * square(facing)) * (0.87 + 0.13 * currents);
    rimLight *= mix(1.0, 0.38 + 0.62 * smoothstep(-0.22, 0.52, bx), smoothstep(0.12, 0.30, q.y));
    color += ubuf.gold * (rim * 0.69 * rimLight + ember * 0.12 * skinLight) * glow;
    float materialGrain = backgroundFbm(p * vec2(171.0, 207.0), ubuf.seed + 19.0) - 0.5;
    color += ubuf.coral * materialGrain * max(ubuf.grain, 0.0) * 2.4 * body;
    color += (backgroundHash(floor(v_uv * res), ubuf.seed) - 0.5) * max(ubuf.grain, 0.0);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * ubuf.qt_Opacity;
}
