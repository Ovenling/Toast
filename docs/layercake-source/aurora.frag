#version 440
layout(location = 0) in vec2 v_uv;
layout(location = 0) out vec4 fragColor;
layout(std140, binding = 0) uniform buf {
    mat4 qt_Matrix;
    float qt_Opacity;
    float layercake_time;
    float speed;
    float wave_amplitude;
    float wave_detail;
    float ribbon_y;
    float ribbon_width;
    float filament_density;
    float glow;
    vec3 background;
    vec3 gold;
    vec3 teal;
} ubuf;

void main() {
    vec2 p = v_uv;
    float t = ubuf.layercake_time * ubuf.speed;
    float wave = sin(p.x * 5.0 + t) * ubuf.wave_amplitude
               + sin(p.x * 11.0 - t) * ubuf.wave_detail;
    float ribbon = exp(-abs(p.y - ubuf.ribbon_y - wave) * ubuf.ribbon_width);
    float fine = pow(0.5 + 0.5 * sin((p.y - wave) * ubuf.filament_density
                                  + p.x * 7.0), 7.0);
    vec3 hue = mix(ubuf.gold, ubuf.teal, smoothstep(0.1, 1.0, p.x));
    vec3 color = ubuf.background + hue * ribbon * (0.38 + fine * 0.36) * ubuf.glow;
    fragColor = vec4(color * ubuf.qt_Opacity, ubuf.qt_Opacity);
}
