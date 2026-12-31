#version 440
layout(location = 0) in vec2 v_uv;
layout(location = 0) out vec4 fragColor;
layout(std140, binding = 0) uniform buf {
    mat4 qt_Matrix;
    float qt_Opacity;
    float layercake_time;
    vec2 layercake_resolution;
    float speed;
    float time_offset;
    float spread;
    float detail;
    float glow;
    vec3 blue;
    vec3 violet;
    vec3 rose;
    vec3 cyan;
} ubuf;
float inkHash(vec2 p)
{
    p = fract(p * vec2(123.34, 345.45));
    p += dot(p, p + 34.345);
    return fract(p.x * p.y);
}

float inkNoise(vec2 p)
{
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    float a = inkHash(i);
    float b = inkHash(i + vec2(1.0, 0.0));
    float c = inkHash(i + vec2(0.0, 1.0));
    float d = inkHash(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float inkFbm(vec2 p)
{
    float sum = 0.0;
    float amp = 0.55;
    for (int i = 0; i < 5; ++i) {
        sum += amp * inkNoise(p);
        p = mat2(0.8, -0.6, 0.6, 0.8) * p * 2.04 + 7.13;
        amp *= 0.48;
    }
    return sum;
}

vec2 inkWarp(vec2 p, float t)
{
    vec2 drift = vec2(t * 0.17, -t * 0.065);
    return vec2(inkFbm(p + drift),
                inkFbm(p + drift + vec2(5.2, 1.7))) - 0.5;
}

void renderInk(out vec4 colorOut, in vec2 fragCoord)
{
    vec2 uv = (fragCoord - 0.5 * ubuf.layercake_resolution)
              / ubuf.layercake_resolution.y;
    // time_offset can keep the plume continuous while speed changes.
    float t = ubuf.layercake_time * ubuf.speed + ubuf.time_offset;
    float spread = ubuf.spread;
    float detail = ubuf.detail;
    float glow = ubuf.glow;
    vec3 blue = ubuf.blue;
    vec3 violet = ubuf.violet;
    vec3 rose = ubuf.rose;
    vec3 cyanColor = ubuf.cyan;
    vec2 p = uv * 2.45 / max(spread, 0.05);
    p.x -= 0.09;

    vec2 q = inkWarp(p * 1.17, t);
    vec2 w = p + 0.28 * q;
    vec2 r = inkWarp(w * 1.55 + vec2(4.1, -2.6), -t * 0.63);
    vec2 flow = w + 0.17 * r;
    float fine = inkFbm(flow * (2.2 + 0.55 * detail)
                        + vec2(-t * 0.12, t * 0.08));

    // An elongated silhouette keeps the plume sculptural and leaves dark margins.
    float radial = length(vec2(flow.x / 1.64, flow.y / 0.72));
    float boundary = radial + 0.22 * (fine - 0.52)
                           + 0.07 * sin(flow.x * 4.8 + fine * 8.0);
    float envelope = 1.0 - smoothstep(0.42, 1.17, boundary);
    float body = clamp(envelope * (0.36 + 0.83 * fine), 0.0, 1.0);
    float wisps = (1.0 - smoothstep(0.73, 1.53, boundary))
                * pow(max(fine, 0.0), 3.2) * 0.43;
    float density = clamp(body + wisps, 0.0, 1.0);

    // Nested illumination: blue shadows, pink crest, cyan outer curl.
    float warm = smoothstep(-0.18, 0.81, flow.x + 0.45 * flow.y + 0.25 * r.x);
    float cyan = smoothstep(0.42, 1.21, flow.x - 0.23 * flow.y + 0.38 * q.y);
    vec3 pigment = mix(blue, violet, warm);
    pigment = mix(pigment, rose, warm * (0.31 + 0.46 * fine));
    pigment = mix(pigment, cyanColor, cyan * 0.72);

    float filaments = pow(abs(sin((flow.x * 7.2 + flow.y * 9.4
                         + fine * 13.0 + r.y * 5.0) * 3.14159)), 18.0);
    filaments *= density * (1.0 - density) * detail;
    float lit = 0.20 + 0.85 * density + 0.29 * fine;
    vec3 color = vec3(0.0035, 0.0050, 0.020) + pigment * density * lit;
    color += pigment * filaments * 0.58;
    color += mix(rose, cyanColor, cyan) * pow(density, 3.0)
             * (0.08 + 0.22 * fine) * glow;

    // Low-amplitude deterministic grain stops the soft gradients banding.
    float grain = inkHash(floor(fragCoord * 0.7) + floor(t * 60.0));
    color += (grain - 0.5) * 0.012 * density;
    colorOut = vec4(max(color, 0.0), 1.0);
}
void main()
{
    vec4 color = vec4(0.0);
    vec2 fragCoord = vec2(v_uv.x, 1.0 - v_uv.y) * ubuf.layercake_resolution;
    renderInk(color, fragCoord);
    fragColor = vec4(color.rgb * color.a, color.a) * ubuf.qt_Opacity;
}
