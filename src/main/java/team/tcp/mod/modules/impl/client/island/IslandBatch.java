// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/IslandBatch.java
package team.tcp.mod.modules.impl.client.island;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;

/**
 * 岛内所有「纯色 / 渐变几何」的合批器。
 *
 * <p><b>为什么必须有它</b>：{@code Render2DUtil} 每画一个圆角矩形要发 3 个矩形 + 4 个扇形，
 * 也就是 <b>7 次 draw call</b>。岛上光投影就 3 层，再加底板、内描边、顶部高光、极光、
 * 卡片色条、血条 —— 一帧轻松堆到 40~60 次。HUD 里每次 draw call 都是实打实的驱动开销，
 * 帧率越高这笔账越显眼（同样省下 1 ms，200 FPS 掉 30 帧，60 FPS 只掉 4 帧）。
 *
 * <p>这里改成把全部顶点塞进<b>同一个</b> POSITION_COLOR 缓冲，最后只 flush 一次：
 * <ul>
 *   <li>顶点色自带 alpha，所以半透明与渐变原样保留；</li>
 *   <li>同一个 draw call 内三角面按提交顺序光栅化，因此层叠顺序（投影在最下、光点在最上）不变；</li>
 *   <li>圆角用 8 段圆弧——26 像素高的岛上肉眼分不出和 48 段的区别。</li>
 * </ul>
 *
 * <p>只允许渲染线程使用。
 */
public final class IslandBatch {

    /**
     * 圆角分段数。
     * 原来图省事写了 8 段 —— 26 像素高的岛上一眼就能看出圆角是多边形，业主直接指出「锯齿明显」。
     * 20 段时每段弦长只有 0.3 像素左右，已经低于硬边光栅化能表现的分辨率；
     * 再叠上 IslandManager 里那两级羽化边，边缘才算干净。顶点多一点完全无所谓（远小于一次贴图上传）。
     */
    private static final int ARC_SEGMENTS = 20;

    private final Matrix4f matrix;
    private BufferBuilder buffer;

    public IslandBatch(MatrixStack matrices) {
        this.matrix = matrices.peek().getPositionMatrix();
    }

    private BufferBuilder buffer() {
        if (this.buffer == null) {
            RenderSystem.enableBlend();
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorProgram);
            this.buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
        }
        return this.buffer;
    }

    private void vertex(float x, float y, int argb) {
        this.buffer().vertex(this.matrix, x, y, 0.0f).color(argb);
    }

    /** 按 t 在 a→b 之间插值出 ARGB */
    private static int mix(int a, int b, float t) {
        float u = t < 0.0f ? 0.0f : (t > 1.0f ? 1.0f : t);
        int alpha = (int) ((a >>> 24) + ((b >>> 24) - (a >>> 24)) * u);
        int red = (int) ((a >> 16 & 0xFF) + ((b >> 16 & 0xFF) - (a >> 16 & 0xFF)) * u);
        int green = (int) ((a >> 8 & 0xFF) + ((b >> 8 & 0xFF) - (a >> 8 & 0xFF)) * u);
        int blue = (int) ((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * u);
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    /** 一个带水平渐变的矩形（两个三角形） */
    public void rectGradient(float x1, float y1, float x2, float y2, int left, int right) {
        if (x2 <= x1 || y2 <= y1) {
            return;
        }
        this.vertex(x1, y2, left);
        this.vertex(x2, y2, right);
        this.vertex(x2, y1, right);
        this.vertex(x1, y2, left);
        this.vertex(x2, y1, right);
        this.vertex(x1, y1, left);
    }

    /** 纯色矩形 */
    public void rect(float x, float y, float width, float height, int argb) {
        this.rectGradient(x, y, x + width, y + height, argb, argb);
    }

    /** 圆角扇形：圆心 + 一段圆弧，切成 seg 个三角形 */
    private void arc(float cx, float cy, float r, double from, double to, float baseX, float span, int left, int right) {
        float safeSpan = span <= 0.001f ? 1.0f : span;
        int centerColor = mix(left, right, (cx - baseX) / safeSpan);
        for (int i = 0; i < ARC_SEGMENTS; ++i) {
            double a0 = from + (to - from) * i / ARC_SEGMENTS;
            double a1 = from + (to - from) * (i + 1) / ARC_SEGMENTS;
            float x0 = (float) (cx + Math.cos(a0) * r);
            float y0 = (float) (cy + Math.sin(a0) * r);
            float x1 = (float) (cx + Math.cos(a1) * r);
            float y1 = (float) (cy + Math.sin(a1) * r);
            this.vertex(cx, cy, centerColor);
            this.vertex(x0, y0, mix(left, right, (x0 - baseX) / safeSpan));
            this.vertex(x1, y1, mix(left, right, (x1 - baseX) / safeSpan));
        }
    }

    /**
     * 圆角矩形，顶点色按 x 在 left→right 之间插值。
     * 结构照抄 {@code Render2DUtil.drawRoundedRectGradient}（3 段直边 + 4 个独立扇形），
     * 这样合批前后观感完全一致。
     */
    public void roundedRectGradient(float x, float y, float width, float height, float radius, int left, int right) {
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        float r = Math.min(radius, Math.min(width, height) * 0.5f);
        if (r <= 0.5f) {
            this.rectGradient(x, y, x + width, y + height, left, right);
            return;
        }
        this.rectGradient(x + r, y, x + width - r, y + height, left, right);
        this.rectGradient(x, y + r, x + r, y + height - r, left, right);
        this.rectGradient(x + width - r, y + r, x + width, y + height - r, left, right);
        this.arc(x + r, y + r, r, Math.PI, Math.PI * 1.5, x, width, left, right);
        this.arc(x + width - r, y + r, r, Math.PI * 1.5, Math.PI * 2.0, x, width, left, right);
        this.arc(x + width - r, y + height - r, r, 0.0, Math.PI * 0.5, x, width, left, right);
        this.arc(x + r, y + height - r, r, Math.PI * 0.5, Math.PI, x, width, left, right);
    }

    /** 纯色圆角矩形 */
    public void roundedRect(float x, float y, float width, float height, float radius, int argb) {
        this.roundedRectGradient(x, y, width, height, radius, argb, argb);
    }

    /** 实心圆（三角形扇），用于空闲时的呼吸光点 */
    public void circle(float cx, float cy, float r, int argb, int segments) {
        int seg = Math.max(3, segments);
        for (int i = 0; i < seg; ++i) {
            double a0 = i * Math.PI * 2.0 / seg;
            double a1 = (i + 1) * Math.PI * 2.0 / seg;
            this.vertex(cx, cy, argb);
            this.vertex((float) (cx + Math.cos(a0) * r), (float) (cy + Math.sin(a0) * r), argb);
            this.vertex((float) (cx + Math.cos(a1) * r), (float) (cy + Math.sin(a1) * r), argb);
        }
    }

    /** 轮廓采样暂存：{x, y, nx, ny}，渲染线程独占，避免每段开数组 */
    private static final float[] OUTLINE = new float[4];
    private static final float[] STAR_X = new float[8];
    private static final float[] STAR_Y = new float[8];

    /**
     * 沿圆角矩形轮廓取一个点及其外法线。
     *
     * @param t 归一化周长位置 [0,1)，0 从上边左端起顺时针
     */
    private static void outlinePoint(float x, float y, float w, float h, float r, float t) {
        float top = w - 2.0f * r;
        float side = h - 2.0f * r;
        float arc = (float) (Math.PI * 0.5 * r);
        float total = 2.0f * top + 2.0f * side + 4.0f * arc;
        float d = (t - (float) Math.floor(t)) * total;

        if (d < top) {
            OUTLINE[0] = x + r + d;
            OUTLINE[1] = y;
            OUTLINE[2] = 0.0f;
            OUTLINE[3] = -1.0f;
            return;
        }
        d -= top;
        if (d < arc) { // 右上
            float a = -1.5707964f + d / r;
            OUTLINE[2] = (float) Math.cos(a);
            OUTLINE[3] = (float) Math.sin(a);
            OUTLINE[0] = x + w - r + OUTLINE[2] * r;
            OUTLINE[1] = y + r + OUTLINE[3] * r;
            return;
        }
        d -= arc;
        if (d < side) {
            OUTLINE[0] = x + w;
            OUTLINE[1] = y + r + d;
            OUTLINE[2] = 1.0f;
            OUTLINE[3] = 0.0f;
            return;
        }
        d -= side;
        if (d < arc) { // 右下
            float a = d / r;
            OUTLINE[2] = (float) Math.cos(a);
            OUTLINE[3] = (float) Math.sin(a);
            OUTLINE[0] = x + w - r + OUTLINE[2] * r;
            OUTLINE[1] = y + h - r + OUTLINE[3] * r;
            return;
        }
        d -= arc;
        if (d < top) {
            OUTLINE[0] = x + w - r - d;
            OUTLINE[1] = y + h;
            OUTLINE[2] = 0.0f;
            OUTLINE[3] = 1.0f;
            return;
        }
        d -= top;
        if (d < arc) { // 左下
            float a = 1.5707964f + d / r;
            OUTLINE[2] = (float) Math.cos(a);
            OUTLINE[3] = (float) Math.sin(a);
            OUTLINE[0] = x + r + OUTLINE[2] * r;
            OUTLINE[1] = y + h - r + OUTLINE[3] * r;
            return;
        }
        d -= arc;
        if (d < side) {
            OUTLINE[0] = x;
            OUTLINE[1] = y + h - r - d;
            OUTLINE[2] = -1.0f;
            OUTLINE[3] = 0.0f;
            return;
        }
        d -= side; // 左上
        float a = 3.1415927f + d / r;
        OUTLINE[2] = (float) Math.cos(a);
        OUTLINE[3] = (float) Math.sin(a);
        OUTLINE[0] = x + r + OUTLINE[2] * r;
        OUTLINE[1] = y + r + OUTLINE[3] * r;
    }

    /**
     * 沿圆角矩形轮廓铺一圈等宽四边形，也就是「可变色描边」。
     *
     * <p>为什么不用「亮边底板 + 内缩本体」那套：那样描边只能是纯色，
     * 而沿周长做渐变 + 跑一段高光才是灵动岛最有辨识度的部分。
     *
     * @param colorStart    周长 0 处的描边色
     * @param colorEnd      周长 1 处的描边色
     * @param highlight     流光色；传 0 表示不画
     * @param highlightPos  流光中心位置 [0,1)
     * @param highlightSpan 流光半宽（按周长比例）
     */
    public void ring(float x, float y, float width, float height, float radius, float thickness,
                     int colorStart, int colorEnd, int highlight, float highlightPos, float highlightSpan, int segments) {
        float r = Math.min(radius, Math.min(width, height) * 0.5f);
        if (r <= 0.5f) {
            r = 0.5f;
        }
        int seg = Math.max(8, segments);
        float px = 0.0f;
        float py = 0.0f;
        float ix = 0.0f;
        float iy = 0.0f;
        for (int i = 0; i <= seg; ++i) {
            float t = (float) i / seg;
            outlinePoint(x, y, width, height, r, t);
            float nx = OUTLINE[0];
            float ny = OUTLINE[1];
            float nX = OUTLINE[2];
            float nY = OUTLINE[3];
            float tix = nx - nX * thickness;
            float tiy = ny - nY * thickness;
            if (i > 0) {
                int c0 = this.ringColor(t, colorStart, colorEnd, highlight, highlightPos, highlightSpan);
                int c1 = this.ringColor((float) i / seg, colorStart, colorEnd, highlight, highlightPos, highlightSpan);
                // 两段四边形拼成一段环带
                this.vertex(px, py, c0);
                this.vertex(ix, iy, c0);
                this.vertex(tix, tiy, c1);
                this.vertex(px, py, c0);
                this.vertex(tix, tiy, c1);
                this.vertex(nx, ny, c1);
            }
            px = nx;
            py = ny;
            ix = tix;
            iy = tiy;
        }
    }

    /** 沿周长的颜色：底色线性渐变 + 流光按到中心点的环形距离衰减 */
    private int ringColor(float t, int colorStart, int colorEnd, int highlight, float highlightPos, float highlightSpan) {
        int base = mix(colorStart, colorEnd, t);
        if (highlight == 0 || highlightSpan <= 0.0f) {
            return base;
        }
        float distance = Math.abs(t - highlightPos);
        if (distance > 0.5f) {
            distance = 1.0f - distance; // 环形距离
        }
        if (distance >= highlightSpan) {
            return base;
        }
        float weight = 1.0f - distance / highlightSpan;
        weight = weight * weight; // 平方衰减，流光更收束
        return mix(base, highlight, weight);
    }

    /** 四角星（4 长 4 短，共 8 顶点），用扇形三角化成 6 个三角形 */
    public void star(float cx, float cy, float outer, float inner, float rotation, int argb) {
        for (int v = 0; v < 8; ++v) {
            float radius = (v & 1) == 0 ? outer : inner;
            double angle = rotation + v * Math.PI / 4.0;
            STAR_X[v] = cx + (float) Math.cos(angle) * radius;
            STAR_Y[v] = cy + (float) Math.sin(angle) * radius;
        }
        for (int v = 1; v <= 6; ++v) {
            this.vertex(STAR_X[0], STAR_Y[0], argb);
            this.vertex(STAR_X[v], STAR_Y[v], argb);
            this.vertex(STAR_X[v + 1], STAR_Y[v + 1], argb);
        }
    }

    /** 推送并绘制。空批次直接返回，不会产生 draw call。 */
    public void flush() {
        if (this.buffer == null) {
            return;
        }
        BufferRenderer.drawWithGlobalProgram((BuiltBuffer) this.buffer.end());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        this.buffer = null;
    }
}
