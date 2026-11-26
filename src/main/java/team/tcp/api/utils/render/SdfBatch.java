// F:/TCPHack/src/main/java/team/tcp/api/utils/render/SdfBatch.java
package team.tcp.api.utils.render;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormatElement;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import org.ladysnake.satin.api.managed.ManagedCoreShader;
import org.ladysnake.satin.api.managed.ShaderEffectManager;

/**
 * 圆角矩形 / 圆 / 描边 / 柔阴影的<b>解析式抗锯齿</b>批渲染器。
 *
 * <p><b>为什么要有它</b>：项目原来的圆角是三角形拼出来的硬边多边形，像素只有
 * 「完全在内 / 完全在外」两种覆盖率，圆弧必然出现 1px 台阶；当时的补救是在外面垫
 * 两层极窄的半透明形状（0.45px @34% / 0.90px @15%）假装覆盖率 —— 于是边缘虽然
 * 「软」了一点，却换来一圈看得见的羽化环、叠层阴影的同心纹，以及渐变上的色带。
 *
 * <p>这里换成 Skia 那套做法的等价实现（参考实现 bullww 直接上 Skija 画路径）：
 * 每个形状只发一个 quad，片元里算「到圆角矩形边界的有符号距离」，
 * 覆盖率直接由距离得到 —— 圆角是连续斜坡，描边是解析环，柔阴影是一次连续衰减，
 * 渐变再叠半个 LSB 的抖动消色带。
 *
 * <h3>顶点数据怎么带（为什么不用自定义顶点属性）</h3>
 * {@code BufferBuilder} 只能写标准元素（position / color / uv / overlay / light / normal），
 * 自定义 GENERIC 元素没有写入通道。所以这里组了一个<b>全部由原版元素拼成的格式</b>：
 * <ul>
 *   <li>{@code Position} = 形状局部坐标（GUI 像素，原点在形状中心）——
 *       顶点写入时用的矩阵额外带上了「平移到形状中心」，所以 shader 里拿到的是局部坐标；</li>
 *   <li>{@code Color} = 顶点色，横向/对角渐变直接靠光栅化插值，不需要额外面元；</li>
 *   <li>{@code UV0} = (halfWidth, halfHeight)；</li>
 *   <li>{@code UV1}(overlay 槽) = 流光相位与强度，避免依赖 uniform（uniform 要在正确的
 *       程序绑定时机设置，容易踩 GL 状态）；</li>
 *   <li>{@code UV2}(light 槽) = 打包后的 (radius×8, mode×4096 + stroke×16)。</li>
 * </ul>
 * 于是全部圆角矩形共用一个 draw call，顶点数还比原来少两个数量级。
 *
 * <p>着色器：{@code assets/tcp/shaders/core/sdf_round.{json,vsh,fsh}}，
 * 由 Satin 的 {@link ShaderEffectManager#manageCoreShader} 负责加载与热重载。
 *
 * <p>只允许渲染线程访问。着色器不可用时 {@link #available()} 返回 false，
 * 调用方应回退到原来的三角形路径（见 IslandManager）。
 */
public final class SdfBatch {

    /**
     * Position + Color + UV0 + UV1(overlay) + UV2(light)。
     *
     * <p>全部用原版元素拼：{@code BufferBuilder} 的 {@code texture()/overlay()/light()}
     * 正好分别写 UV0 / UV1 / UV2，既不用自定义元素，也不用额外 uniform。
     * 元素名（Position/Color/UV0/UV1/UV2）就是 shader 里 {@code in} 变量的名字。
     */
    public static final VertexFormat FORMAT = VertexFormat.builder()
            .add("Position", VertexFormatElement.POSITION)
            .add("Color", VertexFormatElement.COLOR)
            .add("UV0", VertexFormatElement.UV_0)
            .add("UV1", VertexFormatElement.UV_1)
            .add("UV2", VertexFormatElement.UV_2)
            .build();

    private static final Identifier SHADER_ID = Identifier.of("tcp", "sdf_round");

    /** 形状类型，打包进 UV2.y 的高位 */
    private static final int MODE_FILL = 0;
    /** 描边 + 绕圈流光 */
    private static final int MODE_STROKE_FLOW = 1;
    /** 连续衰减的柔阴影 */
    private static final int MODE_SHADOW = 2;
    /** 静态描边（不跑流光） */
    private static final int MODE_STROKE = 3;

    private static ManagedCoreShader shader;
    private static boolean initTried;
    private static boolean initFailed;
    /** 只在第一次成功时打一条日志：业主需要能确认"到底有没有走 SDF"，而不是靠肉眼猜 */
    private static boolean announced;

    private final Matrix4f matrix;
    private BufferBuilder buffer;
    /** 流光相位（弧度）与强度，跟着顶点走 */
    private float phase;
    private float sheen = 0.0f;

    public SdfBatch(MatrixStack matrices) {
        this.matrix = new Matrix4f(matrices.peek().getPositionMatrix());
    }

    /**
     * 本帧能不能用 SDF 通路。
     *
     * <p>首次调用时向 Satin 注册着色器；资源还没加载完、着色器编译失败、
     * 或者 Satin 没初始化，都会返回 false，调用方回退旧通路，绝不让 HUD 消失。
     */
    public static boolean available() {
        if (initFailed) {
            return false;
        }
        if (shader == null) {
            if (initTried) {
                return false;
            }
            initTried = true;
            try {
                shader = ShaderEffectManager.getInstance().manageCoreShader(SHADER_ID, FORMAT);
            } catch (Throwable t) {
                initFailed = true;
                System.err.println("[tcp Client] SDF 圆角着色器注册失败，灵动岛回退三角形通路: " + t);
                return false;
            }
        }
        try {
            boolean ready = shader.getProgram() != null;
            if (ready && !announced) {
                announced = true;
                System.out.println("[tcp Client] 灵动岛已启用 SDF 解析式抗锯齿（tcp:sdf_round）");
            }
            return ready;
        } catch (Throwable t) {
            initFailed = true;
            System.err.println("[tcp Client] SDF 着色器不可用，灵动岛回退三角形通路: " + t);
            return false;
        }
    }

    /** 设置绕圈流光的相位（弧度）与强度（0 = 不跑流光） */
    public void setFlow(float radians, float amount) {
        this.phase = radians;
        this.sheen = amount;
    }

    /** 实心圆角矩形；颜色沿 x 从 left 渐变到 right。radius 给到 min(w,h)/2 就是胶囊/圆。 */
    public void fill(float x, float y, float width, float height, float radius, int left, int right) {
        this.quad(x, y, width, height, radius, 0.0f, MODE_FILL, left, right, right, left);
    }

    /** 纯色实心圆角矩形 */
    public void fill(float x, float y, float width, float height, float radius, int argb) {
        this.fill(x, y, width, height, radius, argb, argb);
    }

    /**
     * 解析式描边（环），颜色沿 135° 对角从 start 渐变到 end。
     *
     * @param thickness 描边总宽度（GUI 像素）
     * @param flow      true=边缘跑一圈流光，false=静态描边
     */
    public void stroke(float x, float y, float width, float height, float radius, float thickness,
                       int start, int end, boolean flow) {
        this.quad(x, y, width, height, radius, thickness * 0.5f,
                flow ? MODE_STROKE_FLOW : MODE_STROKE, start, end, end, end);
    }

    /** 连续衰减的柔阴影（一次 quad 顶掉原来 N 层同心半透明） */
    public void shadow(float x, float y, float width, float height, float radius, float blur, int argb) {
        this.quad(x, y, width, height, radius, blur, MODE_SHADOW, argb, argb, argb, argb);
    }

    /**
     * 发一个形状的 quad。
     *
     * <p>顶点顺序与 {@code IslandBatch} 一致（两个三角形），四个角的颜色分开传：
     * 横向渐变给 left/right，135° 对角渐变给 TL 与 BR，光栅化插值就够了。
     */
    private void quad(float x, float y, float width, float height, float radius, float stroke, int mode,
                      int cTL, int cTR, int cBR, int cBL) {
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        float hw = width * 0.5f;
        float hh = height * 0.5f;
        // 顶点写的是局部坐标，所以这里把「平移到形状中心」并进写入矩阵
        Matrix4f local = new Matrix4f(this.matrix).translate(x + hw, y + hh, 0.0f);
        int packedRadius = clampInt(Math.round(radius * 8.0f), 0, 65535);
        int packedParams = mode * 4096 + clampInt(Math.round(stroke * 16.0f), 0, 4095);
        int packedPhase = clampInt(Math.round(this.phase * 1000.0f), 0, 65535);
        int packedSheen = clampInt(Math.round(this.sheen * 1000.0f), 0, 1000);
        BufferBuilder b = this.buffer();
        this.vertex(b, local, -hw, -hh, packedRadius, packedParams, packedPhase, packedSheen, cTL, hw, hh);
        this.vertex(b, local, hw, -hh, packedRadius, packedParams, packedPhase, packedSheen, cTR, hw, hh);
        this.vertex(b, local, hw, hh, packedRadius, packedParams, packedPhase, packedSheen, cBR, hw, hh);
        this.vertex(b, local, -hw, -hh, packedRadius, packedParams, packedPhase, packedSheen, cTL, hw, hh);
        this.vertex(b, local, hw, hh, packedRadius, packedParams, packedPhase, packedSheen, cBR, hw, hh);
        this.vertex(b, local, -hw, hh, packedRadius, packedParams, packedPhase, packedSheen, cBL, hw, hh);
    }

    private void vertex(BufferBuilder b, Matrix4f local, float lx, float ly,
                        int radius, int params, int phase, int sheen, int color, float hw, float hh) {
        b.vertex(local, lx, ly, 0.0f).color(color).texture(hw, hh)
                .overlay(phase, sheen).light(radius, params);
    }

    private BufferBuilder buffer() {
        if (this.buffer == null) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            this.buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, FORMAT);
        }
        return this.buffer;
    }

    /** 推送并绘制；空批次不产生 draw call。 */
    public void flush() {
        if (this.buffer == null) {
            return;
        }
        BuiltBuffer built = this.buffer.end();
        this.buffer = null;
        RenderSystem.setShader(() -> shader.getProgram());
        BufferRenderer.drawWithGlobalProgram(built);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static int clampInt(int value, int min, int max) {
        return value < min ? min : (value > max ? max : value);
    }
}
