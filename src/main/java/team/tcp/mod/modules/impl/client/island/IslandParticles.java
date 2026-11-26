// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/IslandParticles.java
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

import java.util.Random;

/**
 * 星芒粒子系统（四角星）。
 *
 * <p>性能取舍：
 * <ul>
 *   <li>固定容量数组 + 原地紧凑，零分配、零 GC；</li>
 *   <li>所有粒子合批进<b>一个</b> TRIANGLES 缓冲，整屏只出 1 次 draw call
 *       （逐粒子一次 draw call 在 HUD 里是不可接受的）；</li>
 *   <li>关掉粒子时 {@link #isEmpty()} 直接短路，不建缓冲。</li>
 * </ul>
 *
 * <p>只允许渲染线程访问。
 */
public final class IslandParticles {

    private static final int MAX = 28;
    /** 四角星 = 8 个顶点（4 长 4 短） */
    private static final int VERTS = 8;

    private final float[] px = new float[MAX];
    private final float[] py = new float[MAX];
    private final float[] vx = new float[MAX];
    private final float[] vy = new float[MAX];
    private final float[] life = new float[MAX];
    private final float[] maxLife = new float[MAX];
    private final float[] size = new float[MAX];
    private final float[] rot = new float[MAX];
    private final float[] spin = new float[MAX];
    private final float[] cr = new float[MAX];
    private final float[] cg = new float[MAX];
    private final float[] cb = new float[MAX];

    /** 星芒顶点暂存（渲染线程独占），避免每颗粒子开数组 */
    private static final float[] POINT_X = new float[VERTS];
    private static final float[] POINT_Y = new float[VERTS];

    private int count;
    private final Random random = new Random();

    public boolean isEmpty() {
        return this.count == 0;
    }

    public void clear() {
        this.count = 0;
    }

    /** 从 (cx, cy) 迸发 amount 颗粒子；超出容量时丢弃最旧的 */
    public void burst(float cx, float cy, float radius, int amount, int argb) {
        float baseR = (argb >> 16 & 0xFF) / 255.0f;
        float baseG = (argb >> 8 & 0xFF) / 255.0f;
        float baseB = (argb & 0xFF) / 255.0f;
        for (int i = 0; i < amount; ++i) {
            int slot;
            if (this.count < MAX) {
                slot = this.count++;
            } else {
                slot = this.random.nextInt(MAX);
            }
            double angle = this.random.nextDouble() * Math.PI * 2.0;
            float speed = radius * (0.9f + this.random.nextFloat() * 1.6f);
            this.px[slot] = cx + (float) Math.cos(angle) * radius * 0.35f;
            this.py[slot] = cy + (float) Math.sin(angle) * radius * 0.25f;
            this.vx[slot] = (float) Math.cos(angle) * speed;
            this.vy[slot] = (float) Math.sin(angle) * speed - radius * 0.9f;
            this.maxLife[slot] = 0.45f + this.random.nextFloat() * 0.45f;
            this.life[slot] = this.maxLife[slot];
            this.size[slot] = radius * (0.16f + this.random.nextFloat() * 0.16f);
            this.rot[slot] = this.random.nextFloat() * 6.2832f;
            this.spin[slot] = (this.random.nextFloat() - 0.5f) * 5.0f;
            this.cr[slot] = baseR;
            this.cg[slot] = baseG;
            this.cb[slot] = baseB;
        }
    }

    public void update(float dt) {
        if (this.count == 0) {
            return;
        }
        if (dt > 0.05f) {
            dt = 0.05f;
        }
        int i = 0;
        while (i < this.count) {
            this.life[i] -= dt;
            if (this.life[i] <= 0.0f) {
                // 尾部元素搬过来，O(1) 移除
                int last = --this.count;
                this.px[i] = this.px[last];
                this.py[i] = this.py[last];
                this.vx[i] = this.vx[last];
                this.vy[i] = this.vy[last];
                this.life[i] = this.life[last];
                this.maxLife[i] = this.maxLife[last];
                this.size[i] = this.size[last];
                this.rot[i] = this.rot[last];
                this.spin[i] = this.spin[last];
                this.cr[i] = this.cr[last];
                this.cg[i] = this.cg[last];
                this.cb[i] = this.cb[last];
                continue;
            }
            this.vy[i] += 34.0f * dt;      // 轻微下坠，别飘得像气泡
            this.vx[i] *= 1.0f - 1.6f * dt; // 空气阻力
            this.vy[i] *= 1.0f - 1.6f * dt;
            this.px[i] += this.vx[i] * dt;
            this.py[i] += this.vy[i] * dt;
            this.rot[i] += this.spin[i] * dt;
            ++i;
        }
    }

    /** 一次 draw call 画完所有粒子 */
    public void render(MatrixStack matrices) {
        if (this.count == 0) {
            return;
        }
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BufferBuilder buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
        // 有粒子 ≠ 有顶点：全部粒子都处在"几乎全透明"的淡入/淡出段时，上面的循环会
        // 一个顶点都不写，此时 end() 会抛 IllegalStateException: BufferBuilder was empty
        // （1.21 的空缓冲保护）。这个标记就是用来区分这两种情况的。
        boolean anyVertex = false;
        for (int i = 0; i < this.count; ++i) {
            float t = this.life[i] / this.maxLife[i];
            // 前 25% 淡入，之后淡出
            float alpha = t > 0.75f ? (1.0f - t) * 4.0f : t / 0.75f;
            if (alpha <= 0.01f) {
                continue;
            }
            alpha = Math.min(1.0f, alpha);
            int a = (int) (alpha * 255.0f);
            int color = a << 24 | (int) (this.cr[i] * 255.0f) << 16 | (int) (this.cg[i] * 255.0f) << 8 | (int) (this.cb[i] * 255.0f);
            float outer = this.size[i] * (0.5f + 0.5f * alpha);
            float inner = outer * 0.36f;
            float cxp = this.px[i];
            float cyp = this.py[i];
            float rot0 = this.rot[i];
            // 先算 8 个星芒顶点（4 长 4 短交替），复用的静态数组，不产生分配
            for (int v = 0; v < VERTS; ++v) {
                float radius = (v & 1) == 0 ? outer : inner;
                double ang = rot0 + v * Math.PI / 4.0;
                POINT_X[v] = cxp + (float) Math.cos(ang) * radius;
                POINT_Y[v] = cyp + (float) Math.sin(ang) * radius;
            }
            // 以 0 号为扇心三角化：8 个顶点 → 6 个三角形
            for (int v = 1; v <= VERTS - 2; ++v) {
                buffer.vertex(matrix, POINT_X[0], POINT_Y[0], 0.0f).color(color);
                buffer.vertex(matrix, POINT_X[v], POINT_Y[v], 0.0f).color(color);
                buffer.vertex(matrix, POINT_X[v + 1], POINT_Y[v + 1], 0.0f).color(color);
            }
            anyVertex = true;
        }
        if (anyVertex) {
            BufferRenderer.drawWithGlobalProgram((BuiltBuffer) buffer.end());
        }
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

}
