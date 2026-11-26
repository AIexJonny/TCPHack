#version 150

// 圆角矩形 / 圆 / 描边 / 柔阴影的解析式抗锯齿。
//
// 这里算的是「像素到形状边界的有符号距离」，覆盖率直接由距离得到：
// 圆角是连续的亚像素斜坡，而不是靠外面垫两层半透明形状假装出来的台阶。
// 参考实现 bullww 用 Skia(Skija) 画路径拿到同样的东西，这里用零依赖的 core shader 复刻。
in vec4 vColor;
in vec2 vLocal;
in vec2 vHalf;
in vec2 vAux;
in vec2 vPack;

uniform vec4 ColorModulator;

out vec4 fragColor;

float sdRoundBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + vec2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - r;
}

// 8bit 渐变在暗底上会起色带：加半个 LSB 的噪声打散它（看不出来，但色带没了）
float dither(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
}

void main() {
    float radius = vPack.x * 0.125;
    float mode = floor(vPack.y / 4096.0);
    float stroke = (vPack.y - mode * 4096.0) * 0.0625;
    float phase = vAux.x * 0.001;
    float sheenAmp = vAux.y * 0.001;

    vec2 halfSize = max(vHalf, vec2(0.001));
    float r = clamp(radius, 0.0, min(halfSize.x, halfSize.y));
    float d = sdRoundBox(vLocal, halfSize, r);

    vec3 rgb = vColor.rgb;
    float alpha = vColor.a;

    if (mode > 1.5 && mode < 2.5) {
        // 2 = 柔阴影：一个 quad 给出连续衰减（旧做法叠 6 层半透明，会看出同心纹）
        float blur = max(stroke, 0.5);
        float cov = 1.0 - smoothstep(-blur, blur, d);
        cov = cov * cov * (3.0 - 2.0 * cov);
        fragColor = vec4(rgb, alpha * cov) * ColorModulator;
        return;
    }

    if (mode > 0.5) {
        // 1 = 带流光的描边，3 = 静态描边
        d = abs(d) - stroke;
    }

    float aa = max(fwidth(d), 0.001);
    float cov = 1.0 - smoothstep(-aa, aa, d);

    if (mode > 0.5) {
        // 参考图的边框是 135° 的<b>四段</b>渐变（左上 .5 → 30% .08 → 70% .02 → 右下 .25），
        // 特点是「两端抬亮、中段压暗」，而不是"一端亮一端暗"。
        // 用两顶点色做线性插值时做不到这个形状，于是两端看起来亮度差很多 ——
        // 业主反馈的"胶囊左右两个半圆有色差"就是这么来的：这里补一条中段压暗曲线，
        // 让两端的读数接近，同时保留 135° 的方向感。
        vec2 n = vLocal / max(halfSize, vec2(0.001));
        float t = clamp((n.x + n.y) * 0.25 + 0.5, 0.0, 1.0);
        float ends = pow(abs(2.0 * t - 1.0), 1.4);
        alpha *= mix(0.22, 1.0, ends);
    }

    if (sheenAmp > 0.001 && mode > 0.5) {
        // 流光：绕形状中心旋转的方向光 —— 收一档强度，免得把两端的色差放大
        vec2 nd = normalize(vLocal + vec2(0.0001, 0.0001));
        vec2 dir = vec2(cos(phase), sin(phase));
        float sheen = pow(max(dot(nd, dir), 0.0), 10.0) * sheenAmp;
        rgb = mix(rgb, vec3(1.0), sheen * 0.35);
        alpha = min(1.0, alpha * (1.0 + sheen * 0.25));
    }

    rgb += dither(gl_FragCoord.xy) / 255.0;
    fragColor = vec4(rgb, alpha * cov) * ColorModulator;
}
