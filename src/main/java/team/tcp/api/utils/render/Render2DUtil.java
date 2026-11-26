// F:/TCPHack/src/main/java/team/tcp/api/utils/render/Render2DUtil.java
// 反编译来源：CFR 0.152
package team.tcp.api.utils.render;

import com.mojang.blaze3d.systems.RenderSystem;
import team.tcp.api.utils.Wrapper;

import java.awt.Color;
import java.util.function.DoubleFunction;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;

/**
 * 2D 立即模式绘制工具。
 *
 * <h2>为什么要有「帧级批处理」（第 9 轮性能改造）</h2>
 *
 * <p>改造前<b>每一个图元都是一次完整的绘制调用</b>：
 * Tessellator.begin()（每次新建一个 BufferBuilder）+ drawWithGlobalProgram。
 * 而 UI 里图元数量是被「放大」的：
 * <ul>
 *   <li>drawRoundedRect = 3 个矩形 + 4 个圆角扇形 = <b>7 次</b>；</li>
 *   <li>drawDropShadow = 3 层圆角矩形 = <b>21 次</b>；</li>
 *   <li>一片雪花 = 9 条线 = <b>9 次</b>（100 片就是 900 次）；</li>
 *   <li>drawSegmentedRect 每一段都是 1 次。</li>
 * </ul>
 * 一个打开状态的 ClickGUI 一帧轻松上千次绘制调用，CPU 全耗在提交上 —— 这是「UI 只有 20 FPS」的主因。
 *
 * <h2>批处理怎么工作</h2>
 *
 * <p>调用 {@link #beginBatch()} 之后，所有纯色图元不再各自开缓冲，而是<b>攒进同一个三角形缓冲</b>，
 * 由 {@link #flushBatch()} 一次性提交。画面上「连续的一段纯色图元」于是从上千次调用变成 1 次。
 *
 * <p><b>顺序严格保持</b>：只要出现不是本类负责的绘制（文字、贴图、物品、自定义着色器），
 * 调用方必须先 {@link #flushBatch()}。这些地方已经埋好 flush 点；
 * 一旦漏埋，后果是「后画的矩形盖住先画的字」，而不是崩溃 —— 所以新增绘制路径时务必补上。
 *
 * <p><b>不开启批处理时行为与改造前一致</b>（逐图元一次绘制），因此可以逐屏灰度上线。
 *
 * <p><b>为什么统一用 TRIANGLES</b>：矩形（QUADS）、圆形（TRIANGLE_FAN）、线段（LINES）本来模式不同，
 * 没法塞进同一个缓冲。全部改写成三角形之后才能共用一个缓冲，
 * 且顶点覆盖范围与原实现逐点一致（矩形 = 2 个三角形，扇形 = seg 个三角形，线 = 1px 宽的细长四边形）。
 */
public class Render2DUtil
implements Wrapper {

    // ==================== 帧级批处理 ====================

    /** 攒顶点的共享缓冲；null 表示当前没有待提交的几何 */
    private static BufferBuilder batch;
    /** 是否处于批处理窗口内（窗口外一律走「一次一绘制」的老路径） */
    private static boolean batchActive;
    /** 攒进 batch 的顶点当时全局着色器颜色是什么（它变了必须先提交，否则颜色会被串改） */
    private static final float[] BATCH_COLOR = new float[]{1.0f, 1.0f, 1.0f, 1.0f};
    /** 本帧已提交的绘制调用数（诊断用，beginBatch 时清零） */
    private static int drawCalls;
    /**
     * 缓冲里是否真的写进过顶点。
     *
     * <p>{@code BufferBuilder.end()} 对空缓冲会抛 {@code IllegalStateException: BufferBuilder was empty}
     * → 渲染线程异常 = 崩客户端。所以「创建了缓冲」不等于「可以提交」，必须看这个标记。
     */
    private static boolean batchDirty;
    private static boolean reportedEmptyBuffer;
    /** beginBatch/endBatch 的嵌套深度（只有归零时才真正收尾） */
    private static int batchDepth;

    private Render2DUtil() {
    }

    /**
     * 总开关（由 {@code ClientSetting → BatchRender} 每帧同步）。
     *
     * <p>关掉之后 {@link #beginBatch()} 只累加深度、不进入批处理模式，
     * 所有图元立刻走**原有的「一次一绘制」路径** —— 也就是改动前的行为逐字恢复。
     * 这是给业主做 A/B 用的回退阀：怀疑批处理改了观感时，关掉它即可对照。
     */
    private static boolean batchAllowed = true;

    public static void setBatchAllowed(boolean allowed) {
        batchAllowed = allowed;
    }

    /** 开启批处理窗口。由屏幕的 render 在绘制开始处调用。 */
    public static void beginBatch() {
        // 用计数而不是布尔：屏幕与 HUD 万一嵌套渲染，内层 endBatch 不该把外层的窗口关掉
        ++batchDepth;
        if (batchActive || !batchAllowed) {
            return;
        }
        batchActive = true;
        batchDirty = false;
        drawCalls = 0;
        System.arraycopy(RenderSystem.getShaderColor(), 0, BATCH_COLOR, 0, 4);
    }

    /** 结束批处理窗口：提交剩余几何。必须与 beginBatch 成对（建议 try/finally）。 */
    public static void endBatch() {
        if (batchDepth > 0) {
            --batchDepth;
        }
        if (batchDepth > 0 || !batchActive) {
            return;
        }
        flushBatch();
        batchActive = false;
    }

    public static boolean isBatching() {
        return batchActive;
    }

    /** 本帧已提交的绘制调用数（诊断用） */
    public static int getDrawCalls() {
        return drawCalls;
    }

    /**
     * 提交当前攒下的几何。
     *
     * <p><b>任何不走本类的绘制之前都要先调它</b>（文字 / 贴图 / 物品 / 自定义着色器）。
     * 不在批处理窗口内时是空操作。
     */
    public static void flushBatch() {
        BufferBuilder pending = batch;
        if (pending == null) {
            return;
        }
        boolean ready = batchDirty;
        batch = null;
        batchDirty = false;
        if (!ready) {
            // 空缓冲：永远不要 end()，否则渲染线程直接崩
            Render2DUtil.reportEmptyBuffer();
            return;
        }
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        Render2DUtil.drawSafely(pending);
        ++drawCalls;
        // 还原成「老路径每次画完」时的状态，避免影响窗口内的非批处理绘制
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /**
     * 提交一个缓冲，并把「空缓冲」这种致命情况降级成「这一帧少画一点」。
     *
     * <p>{@code BufferBuilder.end()} 对<b>一个顶点都没写过</b>的缓冲会抛
     * {@code IllegalStateException: BufferBuilder was empty}，而渲染线程抛异常 = 崩客户端。
     *
     * <p>哪些图元可能一个顶点都不写：
     * <ul>
     *   <li>{@link #drawLine} 收到零长度线段（{@code lineTriangles} 会提前 return）；</li>
     *   <li>{@link #drawCircle} / 圆角扇形收到 {@code segments <= 0}；</li>
     *   <li>描边方法收到负的 {@code seg}。</li>
     * </ul>
     * 这些以前都会直接崩，现在统一降级。批处理路径另有 dirty 标记作为第一道防线。
     */
    private static void drawSafely(BufferBuilder buffer) {
        try {
            BufferRenderer.drawWithGlobalProgram((BuiltBuffer)buffer.end());
        } catch (IllegalStateException e) {
            Render2DUtil.reportEmptyBuffer();
        }
    }

    /** 空缓冲只报一次（带堆栈），方便定位是谁开了缓冲却没写顶点 */
    private static void reportEmptyBuffer() {
        if (reportedEmptyBuffer) {
            return;
        }
        reportedEmptyBuffer = true;
        System.err.println("[tcp] Render2DUtil: 检测到空批缓冲，已跳过提交（不会崩溃，但这一帧会少画一部分）");
        new Throwable("[tcp] empty 2d batch buffer trace").printStackTrace();
    }

    /**
     * 取一个可写入的三角形缓冲，并保证它和当前全局着色器颜色匹配。
     *
     * <p>着色器颜色是在<b>提交那一刻</b>由 GPU 乘上去的，不是写顶点时写死的。
     * 所以如果期间有人改了它，必须先把老颜色下的几何提交掉，再把颜色恢复回去。
     */
    private static BufferBuilder open() {
        if (batchActive) {
            float[] now = RenderSystem.getShaderColor();
            if (batch != null
                && (now[0] != BATCH_COLOR[0] || now[1] != BATCH_COLOR[1] || now[2] != BATCH_COLOR[2] || now[3] != BATCH_COLOR[3])) {
                RenderSystem.setShaderColor(BATCH_COLOR[0], BATCH_COLOR[1], BATCH_COLOR[2], BATCH_COLOR[3]);
                flushBatch();
                RenderSystem.setShaderColor(now[0], now[1], now[2], now[3]);
            }
            BATCH_COLOR[0] = now[0];
            BATCH_COLOR[1] = now[1];
            BATCH_COLOR[2] = now[2];
            BATCH_COLOR[3] = now[3];
            if (batch == null) {
                batch = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
            }
            return batch;
        }
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        return Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
    }

    /** 关闭一个缓冲：批处理窗口内继续攒着，窗口外立刻提交并还原状态。 */
    private static void close(BufferBuilder buffer) {
        if (buffer == batch) {
            Render2DUtil.batchDirty = true;
            return;
        }
        Render2DUtil.drawSafely(buffer);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /**
     * 开剪刀（裁剪区）前必须先提交批处理几何。
     *
     * <p>为什么：剪刀是<b>绘制时</b>生效的全局状态。若把「剪刀之前」和「剪刀之内」的几何攒进同一个批，
     * 提交时剪刀已经生效，于是<b>本该完整显示的部分被裁掉</b>；关掉剪刀后提交，
     * 则<b>本该被裁掉的部分漏出来</b>。所以开关剪刀都要切断合批。
     *
     * <p>项目里所有 GUI 的 context.enableScissor / disableScissor 都已换成这两个方法。
     */
    public static void scissorOn(DrawContext context, int x1, int y1, int x2, int y2) {
        Render2DUtil.flushBatch();
        context.enableScissor(x1, y1, x2, y2);
    }

    /** 关剪刀。理由同 {@link #scissorOn}。 */
    public static void scissorOff(DrawContext context) {
        Render2DUtil.flushBatch();
        context.disableScissor();
    }

    // ==================== 顶点写入 ====================

    private static void vertex(BufferBuilder buffer, Matrix4f matrix, float x, float y, int color) {
        buffer.vertex(matrix, x, y, 0.0f).color(color);
    }

    /** 左上(x1,y1) 右下(x2,y2) 的实心矩形（2 个三角形，覆盖范围与原 QUADS 逐点一致） */
    private static void rectTriangles(BufferBuilder buffer, Matrix4f matrix, float x1, float y1, float x2, float y2, int color) {
        vertex(buffer, matrix, x1, y2, color);
        vertex(buffer, matrix, x2, y2, color);
        vertex(buffer, matrix, x2, y1, color);
        vertex(buffer, matrix, x1, y2, color);
        vertex(buffer, matrix, x2, y1, color);
        vertex(buffer, matrix, x1, y1, color);
    }

    /** 左右两色插值的矩形 */
    private static void rectTrianglesGradient(BufferBuilder buffer, Matrix4f matrix, float x1, float y1, float x2, float y2, int left, int right) {
        vertex(buffer, matrix, x1, y2, left);
        vertex(buffer, matrix, x2, y2, right);
        vertex(buffer, matrix, x2, y1, right);
        vertex(buffer, matrix, x1, y2, left);
        vertex(buffer, matrix, x2, y1, right);
        vertex(buffer, matrix, x1, y1, left);
    }

    /** 上下两色插值的矩形 */
    private static void rectTrianglesVertical(BufferBuilder buffer, Matrix4f matrix, float x1, float y1, float x2, float y2, int top, int bottom) {
        vertex(buffer, matrix, x1, y2, bottom);
        vertex(buffer, matrix, x2, y2, bottom);
        vertex(buffer, matrix, x2, y1, top);
        vertex(buffer, matrix, x1, y2, bottom);
        vertex(buffer, matrix, x2, y1, top);
        vertex(buffer, matrix, x1, y1, top);
    }

    /** 以 (cx,cy) 为圆心、半径 r、角度 from→to 的扇形（seg 个三角形） */
    private static void fanTriangles(BufferBuilder buffer, Matrix4f matrix, float cx, float cy, float r, double from, double to, int seg, int color) {
        float prevX = (float)((double)cx + Math.cos(from) * (double)r);
        float prevY = (float)((double)cy + Math.sin(from) * (double)r);
        for (int i = 1; i <= seg; ++i) {
            double a = from + (to - from) * (double)i / (double)seg;
            float px = (float)((double)cx + Math.cos(a) * (double)r);
            float py = (float)((double)cy + Math.sin(a) * (double)r);
            vertex(buffer, matrix, cx, cy, color);
            vertex(buffer, matrix, prevX, prevY, color);
            vertex(buffer, matrix, px, py, color);
            prevX = px;
            prevY = py;
        }
    }

    /** 每个顶点按 x 位置取水平渐变色的扇形 */
    private static void fanTrianglesGradient(BufferBuilder buffer, Matrix4f matrix, float cx, float cy, float r, double from, double to, int seg, float baseX, float width, Color ca, Color cb) {
        int center = mixRgb(ca, cb, (cx - baseX) / width);
        float prevX = (float)((double)cx + Math.cos(from) * (double)r);
        float prevY = (float)((double)cy + Math.sin(from) * (double)r);
        int prevC = mixRgb(ca, cb, (prevX - baseX) / width);
        for (int i = 1; i <= seg; ++i) {
            double a = from + (to - from) * (double)i / (double)seg;
            float px = (float)((double)cx + Math.cos(a) * (double)r);
            float py = (float)((double)cy + Math.sin(a) * (double)r);
            int pc = mixRgb(ca, cb, (px - baseX) / width);
            vertex(buffer, matrix, cx, cy, center);
            vertex(buffer, matrix, prevX, prevY, prevC);
            vertex(buffer, matrix, px, py, pc);
            prevX = px;
            prevY = py;
            prevC = pc;
        }
    }

    /**
     * 四角各自指定颜色的四边形（顶点顺序与老实现的 QUADS 逐个一致：
     * A,B,C 一组三角形 + A,C,D 一组）。
     */
    private static void quad4(BufferBuilder buffer, Matrix4f matrix,
                              float ax, float ay, int ca,
                              float bx, float by, int cb,
                              float cx2, float cy2, int cc,
                              float dx, float dy, int cd) {
        vertex(buffer, matrix, ax, ay, ca);
        vertex(buffer, matrix, bx, by, cb);
        vertex(buffer, matrix, cx2, cy2, cc);
        vertex(buffer, matrix, ax, ay, ca);
        vertex(buffer, matrix, cx2, cy2, cc);
        vertex(buffer, matrix, dx, dy, cd);
    }

    /** 1px 宽的线段（原来用 GL 线，改成细四边形后才能和别的图元共用一个缓冲） */
    private static void lineTriangles(BufferBuilder buffer, Matrix4f matrix, float x1, float y1, float x2, float y2, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float)Math.sqrt((double)(dx * dx + dy * dy));
        if (len < 1.0E-4f) {
            return;
        }
        float nx = -dy / len * 0.5f;
        float ny = dx / len * 0.5f;
        vertex(buffer, matrix, x1 + nx, y1 + ny, color);
        vertex(buffer, matrix, x1 - nx, y1 - ny, color);
        vertex(buffer, matrix, x2 - nx, y2 - ny, color);
        vertex(buffer, matrix, x1 + nx, y1 + ny, color);
        vertex(buffer, matrix, x2 - nx, y2 - ny, color);
        vertex(buffer, matrix, x2 + nx, y2 + ny, color);
    }

    // ==================== 对外图元 ====================

    public static void rect(MatrixStack stack, float x1, float y1, float x2, float y2, int color) {
        Render2DUtil.rectFilled(stack, x1, y1, x2, y2, color);
    }

    public static void arrow(MatrixStack matrixStack, float x, float y, Color color) {
        Render2DUtil.drawRectWithOutline(matrixStack, x - 1.0f, y - 1.0f, 2.0f, 2.0f, color, Color.BLACK);
    }

    public static void rectFilled(MatrixStack matrix, float x1, float y1, float x2, float y2, int color) {
        float alpha = (float)(color >> 24 & 0xFF) / 255.0f;
        if ((double)alpha <= 0.01) {
            return;
        }
        if (x1 < x2) {
            float swap = x1;
            x1 = x2;
            x2 = swap;
        }
        if (y1 < y2) {
            float swap = y1;
            y1 = y2;
            y2 = swap;
        }
        BufferBuilder buffer = Render2DUtil.open();
        Render2DUtil.rectTriangles(buffer, matrix.peek().getPositionMatrix(), x1, y2, x2, y1, color);
        Render2DUtil.close(buffer);
    }

    public static void horizontalGradient(MatrixStack matrices, float x1, float y1, float x2, float y2, Color startColor, Color endColor) {
        Render2DUtil.horizontalGradient(matrices, x1, y1, x2, y2, startColor.getRGB(), endColor.getRGB());
    }

    public static void horizontalGradient(MatrixStack matrices, float x1, float y1, float x2, float y2, int startColor, int endColor) {
        BufferBuilder buffer = Render2DUtil.open();
        Render2DUtil.rectTrianglesGradient(buffer, matrices.peek().getPositionMatrix(), x1, y1, x2, y2, startColor, endColor);
        Render2DUtil.close(buffer);
    }

    public static void verticalGradient(MatrixStack matrices, float x1, float y1, float x2, float y2, Color startColor, Color endColor) {
        Render2DUtil.verticalGradient(matrices, x1, y1, x2, y2, startColor.getRGB(), endColor.getRGB());
    }

    public static void verticalGradient(MatrixStack matrices, float x1, float y1, float x2, float y2, int startColor, int endColor) {
        BufferBuilder buffer = Render2DUtil.open();
        Render2DUtil.rectTrianglesVertical(buffer, matrices.peek().getPositionMatrix(), x1, y1, x2, y2, startColor, endColor);
        Render2DUtil.close(buffer);
    }

    public static void drawLine(MatrixStack matrices, float x, float y, float x1, float y1, int color) {
        BufferBuilder buffer = Render2DUtil.open();
        Render2DUtil.lineTriangles(buffer, matrices.peek().getPositionMatrix(), x, y, x1, y1, color);
        Render2DUtil.close(buffer);
    }

    /**
     * 批量绘制列两侧的竖向分段渐变线：所有分段合并进一个缓冲。
     * 原实现每 2 像素一段、每段左右各调一次 drawLine，一列 300px 就是 300 次绘制调用。
     */
    public static void drawSideLines(MatrixStack matrices, float leftX, float rightX, float top, float bottom, float segment, DoubleFunction<Integer> colorAtY) {
        if (bottom <= top || segment <= 0.0f) {
            return;
        }
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        BufferBuilder buffer = Render2DUtil.open();
        for (float yy = top; yy < bottom; yy += segment) {
            float yy2 = Math.min(yy + segment, bottom);
            int c = colorAtY.apply((double)yy);
            Render2DUtil.rectTriangles(buffer, matrix, leftX + 1.0f, yy, leftX, yy2, c);
            Render2DUtil.rectTriangles(buffer, matrix, rightX, yy, rightX - 1.0f, yy2, c);
        }
        Render2DUtil.close(buffer);
    }

    public static void drawRectWithOutline(MatrixStack matrices, float x, float y, float width, float height, Color c, Color c2) {
        // 用量极小（只有一个 arrow 在用），保留「先提交批、再单独画」的老路径，行为完全不变
        Render2DUtil.flushBatch();
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BufferBuilder buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        buffer.vertex(matrix, x, y + height, 0.0f).color(c.getRGB());
        buffer.vertex(matrix, x + width, y + height, 0.0f).color(c.getRGB());
        buffer.vertex(matrix, x + width, y, 0.0f).color(c.getRGB());
        buffer.vertex(matrix, x, y, 0.0f).color(c.getRGB());
        Render2DUtil.drawSafely(buffer);
        buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINE_STRIP, VertexFormats.POSITION_COLOR);
        buffer.vertex(matrix, x, y + height, 0.0f).color(c2.getRGB());
        buffer.vertex(matrix, x + width, y + height, 0.0f).color(c2.getRGB());
        buffer.vertex(matrix, x + width, y, 0.0f).color(c2.getRGB());
        buffer.vertex(matrix, x, y, 0.0f).color(c2.getRGB());
        buffer.vertex(matrix, x, y + height, 0.0f).color(c2.getRGB());
        Render2DUtil.drawSafely(buffer);
        RenderSystem.disableBlend();
    }

    public static void drawRect(MatrixStack matrices, float x, float y, float width, float height, int c) {
        Render2DUtil.rectFilled(matrices, x, y, x + width, y + height, c);
    }

    public static void drawRect(MatrixStack matrices, float x, float y, float width, float height, Color c) {
        Render2DUtil.drawRect(matrices, x, y, width, height, c.getRGB());
    }

    public static void drawRect(DrawContext drawContext, float x, float y, float width, float height, Color c) {
        Render2DUtil.drawRect(drawContext.getMatrices(), x, y, width, height, c);
    }

    public static void drawSegmentedRect(MatrixStack matrices, float x, float y, float width, float height, float segment, DoubleFunction<Integer> colorAtY) {
        if (width <= 0.0f || height <= 0.0f || segment <= 0.0f) {
            return;
        }
        float y1 = y;
        float y2 = y + height;
        float top = Math.min(y1, y2);
        float bottom = Math.max(y1, y2);
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        BufferBuilder buffer = Render2DUtil.open();
        for (float yy = top; yy < bottom; yy += segment) {
            float yy2 = Math.min(yy + segment, bottom);
            int c = colorAtY.apply((double)yy);
            Render2DUtil.rectTriangles(buffer, matrix, x, yy, x + width, yy2, c);
        }
        Render2DUtil.close(buffer);
    }

    public static void drawLutRect(MatrixStack matrices, float x, float y, float width, float height, Identifier texture, int lutHeight, int alpha) {
        if (width == 0.0f || height == 0.0f || lutHeight <= 0 || texture == null) {
            return;
        }
        // 贴图绘制：先提交批处理的纯色几何，否则绘制顺序会反
        Render2DUtil.flushBatch();
        float x1 = x;
        float x2 = x + width;
        float y1 = y;
        float y2 = y + height;
        float left = Math.min(x1, x2);
        float right = Math.max(x1, x2);
        float top = Math.min(y1, y2);
        float bottom = Math.max(y1, y2);
        float denom = (float)Math.max(1, lutHeight - 1);
        float vTop = Math.max(0.0f, Math.min(1.0f, top / denom));
        float vBottom = Math.max(0.0f, Math.min(1.0f, bottom / denom));
        float a = (float)Math.max(0, Math.min(255, alpha)) / 255.0f;
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        RenderSystem.setShaderTexture(0, texture);
        BufferBuilder bufferBuilder = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        float u = 0.5f;
        bufferBuilder.vertex(matrix, left, bottom, 0.0f).texture(u, vBottom).color(1.0f, 1.0f, 1.0f, a);
        bufferBuilder.vertex(matrix, right, bottom, 0.0f).texture(u, vBottom).color(1.0f, 1.0f, 1.0f, a);
        bufferBuilder.vertex(matrix, right, top, 0.0f).texture(u, vTop).color(1.0f, 1.0f, 1.0f, a);
        bufferBuilder.vertex(matrix, left, top, 0.0f).texture(u, vTop).color(1.0f, 1.0f, 1.0f, a);
        Render2DUtil.drawSafely(bufferBuilder);
        RenderSystem.disableBlend();
    }

    /**
     * 绘制整张贴图（UV 0..1）并按 argb 着色。
     * alpha 直接写进顶点色，不依赖 RenderSystem#setShaderColor，因此透明度一定生效。
     */
    public static void drawFullTexture(MatrixStack matrices, float x, float y, float width, float height, Identifier texture, int argb) {
        if (width <= 0.0f || height <= 0.0f || texture == null) {
            return;
        }
        Render2DUtil.flushBatch();
        float a = (float)(argb >>> 24 & 0xFF) / 255.0f;
        float r = (float)(argb >> 16 & 0xFF) / 255.0f;
        float g = (float)(argb >> 8 & 0xFF) / 255.0f;
        float b = (float)(argb & 0xFF) / 255.0f;
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        RenderSystem.setShaderTexture(0, texture);
        BufferBuilder bufferBuilder = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        bufferBuilder.vertex(matrix, x, y + height, 0.0f).texture(0.0f, 1.0f).color(r, g, b, a);
        bufferBuilder.vertex(matrix, x + width, y + height, 0.0f).texture(1.0f, 1.0f).color(r, g, b, a);
        bufferBuilder.vertex(matrix, x + width, y, 0.0f).texture(1.0f, 0.0f).color(r, g, b, a);
        bufferBuilder.vertex(matrix, x, y, 0.0f).texture(0.0f, 0.0f).color(r, g, b, a);
        Render2DUtil.drawSafely(bufferBuilder);
        RenderSystem.disableBlend();
    }

    /**
     * 画贴图的<b>局部区域</b>（UV 自己给）—— 玩家头像要用它：
     * 皮肤是 64x64 的一整张，脸只在 (8,8)-(16,16) 这块，整张画出来会得到一副"全身拼图"。
     *
     * <p>约定与 {@link #drawFullTexture} 一致：x/y 是左上角，y 向下，(u0,v0) 是区域左上角。
     */
    public static void drawTextureRegion(MatrixStack matrices, float x, float y, float width, float height,
                                         Identifier texture, float u0, float v0, float u1, float v1, int argb) {
        if (width <= 0.0f || height <= 0.0f || texture == null) {
            return;
        }
        Render2DUtil.flushBatch();
        float a = (float)(argb >>> 24 & 0xFF) / 255.0f;
        float r = (float)(argb >> 16 & 0xFF) / 255.0f;
        float g = (float)(argb >> 8 & 0xFF) / 255.0f;
        float b = (float)(argb & 0xFF) / 255.0f;
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        RenderSystem.setShaderTexture(0, texture);
        BufferBuilder bufferBuilder = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        bufferBuilder.vertex(matrix, x, y + height, 0.0f).texture(u0, v1).color(r, g, b, a);
        bufferBuilder.vertex(matrix, x + width, y + height, 0.0f).texture(u1, v1).color(r, g, b, a);
        bufferBuilder.vertex(matrix, x + width, y, 0.0f).texture(u1, v0).color(r, g, b, a);
        bufferBuilder.vertex(matrix, x, y, 0.0f).texture(u0, v0).color(r, g, b, a);
        Render2DUtil.drawSafely(bufferBuilder);
        RenderSystem.disableBlend();
    }

    public static boolean isHovered(double mouseX, double mouseY, double x, double y, double width, double height) {
        return mouseX >= x && mouseX - width <= x && mouseY >= y && mouseY - height <= y;
    }

    /**
     * 中心亮、四角淡的方块光晕：4 个四边形组成，中心顶点取 color，其余顶点取 startColor。
     * 注意顶点颜色是<b>逐个指定</b>的，不能简化成左右渐变（那会改变观感）。
     */
    public static void drawGlow(MatrixStack matrices, float x, float y, float width, float height, int color) {
        int startColor = ColorUtil.injectAlpha(color, 20);
        float centerX = x + width / 2.0f;
        float centerY = y + height / 2.0f;
        float x2 = x + width;
        float y2 = y + height;
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        BufferBuilder buffer = Render2DUtil.open();
        Render2DUtil.quad4(buffer, matrix, centerX, centerY, color, x, centerY, startColor, x, y, startColor, centerX, y, startColor);
        Render2DUtil.quad4(buffer, matrix, centerX, centerY, color, centerX, y, startColor, x2, y, startColor, x2, centerY, startColor);
        Render2DUtil.quad4(buffer, matrix, centerX, centerY, color, x, centerY, startColor, x, y2, startColor, centerX, y2, startColor);
        Render2DUtil.quad4(buffer, matrix, centerX, centerY, color, x2, centerY, startColor, x2, y2, startColor, centerX, y2, startColor);
        Render2DUtil.close(buffer);
    }

    public static void drawCircle(MatrixStack matrices, float cx, float cy, float r, Color c, int segments) {
        BufferBuilder buffer = Render2DUtil.open();
        Render2DUtil.fanTriangles(buffer, matrices.peek().getPositionMatrix(), cx, cy, r, 0.0, Math.PI * 2, segments, c.getRGB());
        Render2DUtil.close(buffer);
    }

    public static void drawPill(MatrixStack matrices, float x, float y, float width, float height, Color c) {
        float r = height / 2.0f;
        Render2DUtil.drawRect(matrices, x + r, y, width - 2.0f * r, height, c);
        Render2DUtil.drawCircle(matrices, x + r, y + r, r, c, 64);
        Render2DUtil.drawCircle(matrices, x + width - r, y + r, r, c, 64);
    }

    /**
     * 圆角描边。
     *
     * <p>[第 19 轮·柔和圆角] 原来是 {@code DEBUG_LINE_STRIP} 画的一条 GL 线：
     * 粗细恒为 1px、无法羽化、圆角处一样是硬台阶，而且它会先把批处理刷掉。
     * 现在改成沿轮廓铺一圈三角带（外半径 r+t/2、内半径 r-t/2），并叠一层外羽化：
     * <ul>
     *   <li>粗细可调（按形状尺寸自适应，1.0~1.6px）；</li>
     *   <li>能外扩半透明羽化，圆角处不再"割手"；</li>
     *   <li>进的是同一个顶点批，不再打断合批。</li>
     * </ul>
     * {@code seg} 仍然保留（老调用方按"每角段数"传 6~10），这里换算成整圈采样数。
     */
    public static void drawRoundedStroke(MatrixStack matrices, float x, float y, float width, float height, float radius, Color c, int seg) {
        if (width <= 0.0f || height <= 0.0f || c == null) {
            return;
        }
        float r = Math.min(Math.max(radius, 0.5f), Math.min(width, height) / 2.0f);
        float thickness = Math.max(1.0f, Math.min(1.6f, Math.min(width, height) * 0.09f));
        // 采样密度按周长算，保证长边也不会被拉成折线
        float perimeter = 2.0f * (width - 2.0f * r) + 2.0f * (height - 2.0f * r) + 6.2831855f * r;
        int steps = Math.max(24, Math.min(320, (int)(perimeter / 2.2f)));
        int rgb = c.getRGB();
        int alpha = c.getAlpha();
        Render2DUtil.roundedStrokeBand(matrices, x, y, width, height, r, thickness * 1.9f, (int)(alpha * 0.22f) << 24 | rgb & 0xFFFFFF, steps);
        Render2DUtil.roundedStrokeBand(matrices, x, y, width, height, r, thickness, rgb, steps);
    }

    /** 沿圆角轮廓铺一圈三角带（{@code thickness} 为带宽，向内外各半） */
    private static void roundedStrokeBand(MatrixStack matrices, float x, float y, float width, float height, float r, float thickness, int rgb, int steps) {
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        BufferBuilder buffer = Render2DUtil.open();
        float half = thickness * 0.5f;
        float px = 0.0f;
        float py = 0.0f;
        float qx = 0.0f;
        float qy = 0.0f;
        for (int i = 0; i <= steps; ++i) {
            Render2DUtil.outlinePoint(x, y, width, height, r, (float)i / (float)steps);
            float ox = OUTLINE_X;
            float oy = OUTLINE_Y;
            float nx = OUTLINE_NX;
            float ny = OUTLINE_NY;
            float ix = ox - nx * half;
            float iy = oy - ny * half;
            float jx = ox + nx * half;
            float jy = oy + ny * half;
            if (i > 0) {
                Render2DUtil.tri(buffer, matrix, px, py, qx, qy, jx, jy, rgb);
                Render2DUtil.tri(buffer, matrix, px, py, jx, jy, ix, iy, rgb);
            }
            px = ix;
            py = iy;
            qx = jx;
            qy = jy;
        }
        Render2DUtil.close(buffer);
    }

    /** 轮廓采样暂存：{x, y, 外法线x, 外法线y}（渲染线程独占，避免每段开数组） */
    private static final float[] OUTLINE_XYN = new float[4];
    private static float OUTLINE_X;
    private static float OUTLINE_Y;
    private static float OUTLINE_NX;
    private static float OUTLINE_NY;

    /** 沿圆角矩形轮廓取一点及其外法线；t 为归一化周长位置 [0,1) */
    private static void outlinePoint(float x, float y, float w, float h, float r, float t) {
        float top = w - 2.0f * r;
        float side = h - 2.0f * r;
        float arc = (float)(Math.PI * 0.5 * r);
        float total = 2.0f * Math.max(0.0f, top) + 2.0f * Math.max(0.0f, side) + 4.0f * arc;
        float d = (t - (float)Math.floor(t)) * total;
        float cx;
        float cy;
        float nx;
        float ny;
        if (d < top) {
            cx = x + r + d;
            cy = y;
            nx = 0.0f;
            ny = -1.0f;
        } else if ((d -= top) < arc) {
            float a = -1.5707964f + d / r;
            nx = (float)Math.cos(a);
            ny = (float)Math.sin(a);
            cx = x + w - r + nx * r;
            cy = y + r + ny * r;
        } else if ((d -= arc) < side) {
            cx = x + w;
            cy = y + r + d;
            nx = 1.0f;
            ny = 0.0f;
        } else if ((d -= side) < arc) {
            float a = d / r;
            nx = (float)Math.cos(a);
            ny = (float)Math.sin(a);
            cx = x + w - r + nx * r;
            cy = y + h - r + ny * r;
        } else if ((d -= arc) < top) {
            cx = x + w - r - d;
            cy = y + h;
            nx = 0.0f;
            ny = 1.0f;
        } else if ((d -= top) < arc) {
            float a = 1.5707964f + d / r;
            nx = (float)Math.cos(a);
            ny = (float)Math.sin(a);
            cx = x + r + nx * r;
            cy = y + h - r + ny * r;
        } else if ((d -= arc) < side) {
            cx = x;
            cy = y + h - r - d;
            nx = -1.0f;
            ny = 0.0f;
        } else {
            d -= side;
            float a = 3.1415927f + d / r;
            nx = (float)Math.cos(a);
            ny = (float)Math.sin(a);
            cx = x + r + nx * r;
            cy = y + r + ny * r;
        }
        OUTLINE_X = cx;
        OUTLINE_Y = cy;
        OUTLINE_NX = nx;
        OUTLINE_NY = ny;
    }

    /** 一个三角形（描边带用） */
    private static void tri(BufferBuilder buffer, Matrix4f matrix, float x1, float y1, float x2, float y2, float x3, float y3, int rgb) {
        buffer.vertex(matrix, x1, y1, 0.0f).color(rgb);
        buffer.vertex(matrix, x2, y2, 0.0f).color(rgb);
        buffer.vertex(matrix, x3, y3, 0.0f).color(rgb);
    }

    public static void drawRainbowRoundedStroke(MatrixStack matrices, float x, float y, float width, float height, float radius, int seg, float speed, int alpha) {
        Render2DUtil.flushBatch();
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BufferBuilder buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINE_STRIP, VertexFormats.POSITION_COLOR);
        float r = Math.min(radius, Math.min(width, height) / 2.0f);
        float x1 = x + r;
        float y1 = y + r;
        float x2 = x + width - r;
        float y2 = y + height - r;
        float period = 1000.0f / Math.max(0.001f, speed);
        double t = (double)(System.currentTimeMillis() % (long)period) / (double)period;
        for (int i = 0; i <= seg; ++i) {
            double angle = -1.5707963267948966 + (double)i * 1.5707963267948966 / (double)seg;
            float hue = (float)((angle + Math.PI * 2) / (Math.PI * 2) + t) % 1.0f;
            buffer.vertex(matrix, (float)((double)x2 + Math.cos(angle) * (double)r), (float)((double)y1 + Math.sin(angle) * (double)r), 0.0f).color(alpha << 24 | Color.HSBtoRGB(hue, 1.0f, 1.0f) & 0xFFFFFF);
        }
        for (int i = 0; i <= seg; ++i) {
            double angle = 0.0 + (double)i * 1.5707963267948966 / (double)seg;
            float hue = (float)((angle + Math.PI * 2) / (Math.PI * 2) + t) % 1.0f;
            buffer.vertex(matrix, (float)((double)x2 + Math.cos(angle) * (double)r), (float)((double)y2 + Math.sin(angle) * (double)r), 0.0f).color(alpha << 24 | Color.HSBtoRGB(hue, 1.0f, 1.0f) & 0xFFFFFF);
        }
        for (int i = 0; i <= seg; ++i) {
            double angle = 1.5707963267948966 + (double)i * 1.5707963267948966 / (double)seg;
            float hue = (float)((angle + Math.PI * 2) / (Math.PI * 2) + t) % 1.0f;
            buffer.vertex(matrix, (float)((double)x1 + Math.cos(angle) * (double)r), (float)((double)y2 + Math.sin(angle) * (double)r), 0.0f).color(alpha << 24 | Color.HSBtoRGB(hue, 1.0f, 1.0f) & 0xFFFFFF);
        }
        for (int i = 0; i <= seg; ++i) {
            double angle = Math.PI + (double)i * 1.5707963267948966 / (double)seg;
            float hue = (float)((angle + Math.PI * 2) / (Math.PI * 2) + t) % 1.0f;
            buffer.vertex(matrix, (float)((double)x1 + Math.cos(angle) * (double)r), (float)((double)y1 + Math.sin(angle) * (double)r), 0.0f).color(alpha << 24 | Color.HSBtoRGB(hue, 1.0f, 1.0f) & 0xFFFFFF);
        }
        {
            double aClose = -1.5707963267948966;
            float hueClose = (float)((aClose + Math.PI * 2) / (Math.PI * 2) + t) % 1.0f;
            buffer.vertex(matrix, x2, y1 - r, 0.0f).color(alpha << 24 | Color.HSBtoRGB(hueClose, 1.0f, 1.0f) & 0xFFFFFF);
        }
        Render2DUtil.drawSafely(buffer);
        BufferBuilder inner = Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINE_STRIP, VertexFormats.POSITION_COLOR);
        float rIn = Math.max(0.5f, r - 1.2f);
        for (int i = 0; i <= seg; ++i) {
            double a = -1.5707963267948966 + (double)i * 1.5707963267948966 / (double)seg;
            float hue = (float)((a + Math.PI * 2) / (Math.PI * 2) + t) % 1.0f;
            inner.vertex(matrix, (float)((double)x2 + Math.cos(a) * (double)rIn), (float)((double)y1 + Math.sin(a) * (double)rIn), 0.0f).color(alpha << 24 | Color.HSBtoRGB(hue, 1.0f, 1.0f) & 0xFFFFFF);
        }
        for (int i = 0; i <= seg; ++i) {
            double a = 0.0 + (double)i * 1.5707963267948966 / (double)seg;
            float hue = (float)((a + Math.PI * 2) / (Math.PI * 2) + t) % 1.0f;
            inner.vertex(matrix, (float)((double)x2 + Math.cos(a) * (double)rIn), (float)((double)y2 + Math.sin(a) * (double)rIn), 0.0f).color(alpha << 24 | Color.HSBtoRGB(hue, 1.0f, 1.0f) & 0xFFFFFF);
        }
        for (int i = 0; i <= seg; ++i) {
            double a = 1.5707963267948966 + (double)i * 1.5707963267948966 / (double)seg;
            float hue = (float)((a + Math.PI * 2) / (Math.PI * 2) + t) % 1.0f;
            inner.vertex(matrix, (float)((double)x1 + Math.cos(a) * (double)rIn), (float)((double)y2 + Math.sin(a) * (double)rIn), 0.0f).color(alpha << 24 | Color.HSBtoRGB(hue, 1.0f, 1.0f) & 0xFFFFFF);
        }
        for (int i = 0; i <= seg; ++i) {
            double a = Math.PI + (double)i * 1.5707963267948966 / (double)seg;
            float hue = (float)((a + Math.PI * 2) / (Math.PI * 2) + t) % 1.0f;
            inner.vertex(matrix, (float)((double)x1 + Math.cos(a) * (double)rIn), (float)((double)y1 + Math.sin(a) * (double)rIn), 0.0f).color(alpha << 24 | Color.HSBtoRGB(hue, 1.0f, 1.0f) & 0xFFFFFF);
        }
        {
            double aCloseIn = -1.5707963267948966;
            float hueIn = (float)((aCloseIn + Math.PI * 2) / (Math.PI * 2) + t) % 1.0f;
            inner.vertex(matrix, x2, y1 - rIn, 0.0f).color(alpha << 24 | Color.HSBtoRGB(hueIn, 1.0f, 1.0f) & 0xFFFFFF);
        }
        Render2DUtil.drawSafely(inner);
        RenderSystem.disableBlend();
    }

    public static void drawRoundedRect(MatrixStack matrices, float x, float y, float width, float height, float radius, Color c) {
        Render2DUtil.drawRoundedRect(matrices, x, y, width, height, radius, c, 48);
    }

    /**
     * 圆角矩形：3 个直边矩形 + 4 个「各自独立的小扇形」（每角 seg 个三角形）。
     * 不要把它合并成一个绕一圈的大扇形：顶点数翻 4 倍后圆角处会掉出缺口（曾经踩过）。
     */
    public static void drawRoundedRect(MatrixStack matrices, float x, float y, float width, float height, float radius, Color c, int seg) {
        if (width <= 0.0f || height <= 0.0f || c == null) {
            return;
        }
        if (radius <= 0.0f) {
            Render2DUtil.drawRect(matrices, x, y, width, height, c);
            return;
        }
        float r = Math.min(radius, Math.min(width, height) / 2.0f);
        int rgb = c.getRGB();
        int alpha = c.getAlpha();
        // [第 19 轮·柔和圆角] 两级外羽化 —— 这是参考图"圆角柔和"的真正来源。
        //
        // 本项目所有圆角都是硬边光栅化的三角面：段数已经给到 48 段/角，几何上足够圆，
        // 缺的是**边缘覆盖率**：像素只有"完全在内 / 完全在外"两种，圆弧必然出现 1px 台阶。
        // 外面垫两层极窄的半透明外扩（0.45px / 0.9px，alpha 34% / 15%）就当成了覆盖率，
        // 台阶被抹成斜坡 —— 与灵动岛用的是同一套办法。
        // 只有形状足够大、颜色不透明到看得见时才做，小圆点/全透明不浪费顶点。
        if (alpha > 12 && r >= 1.5f) {
            int segFeather = Math.max(6, seg / 2);
            Render2DUtil.roundedRectRaw(matrices, x - 0.45f, y - 0.45f, width + 0.90f, height + 0.90f, r + 0.45f,
                    (int)(alpha * 0.34f) << 24 | rgb & 0xFFFFFF, segFeather);
            Render2DUtil.roundedRectRaw(matrices, x - 0.90f, y - 0.90f, width + 1.80f, height + 1.80f, r + 0.90f,
                    (int)(alpha * 0.15f) << 24 | rgb & 0xFFFFFF, segFeather);
        }
        Render2DUtil.roundedRectRaw(matrices, x, y, width, height, r, rgb, seg);
    }

    /**
     * 圆角矩形的裸画法（不做任何羽化）。
     *
     * <p>拆出来是为了让 {@link #drawRoundedRect} 能在外层垫羽化层而不会递归调用自己。
     */
    private static void roundedRectRaw(MatrixStack matrices, float x, float y, float width, float height, float r, int rgb, int seg) {
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        float rr = Math.max(0.0f, Math.min(r, Math.min(width, height) / 2.0f));
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        BufferBuilder buffer = Render2DUtil.open();
        if (rr <= 0.01f) {
            Render2DUtil.rectTriangles(buffer, matrix, x, y, x + width, y + height, rgb);
            Render2DUtil.close(buffer);
            return;
        }
        Render2DUtil.rectTriangles(buffer, matrix, x + rr, y, x + width - rr, y + height, rgb);
        Render2DUtil.rectTriangles(buffer, matrix, x, y + rr, x + rr, y + height - rr, rgb);
        Render2DUtil.rectTriangles(buffer, matrix, x + width - rr, y + rr, x + width, y + height - rr, rgb);
        Render2DUtil.fanTriangles(buffer, matrix, x + rr, y + rr, rr, Math.PI, 4.71238898038469, seg, rgb);
        Render2DUtil.fanTriangles(buffer, matrix, x + width - rr, y + rr, rr, 4.71238898038469, 6.283185307179586, seg, rgb);
        Render2DUtil.fanTriangles(buffer, matrix, x + width - rr, y + height - rr, rr, 0.0, 1.5707963267948966, seg, rgb);
        Render2DUtil.fanTriangles(buffer, matrix, x + rr, y + height - rr, rr, 1.5707963267948966, Math.PI, seg, rgb);
        Render2DUtil.close(buffer);
    }

    /** 水平渐变圆角矩形：顶点色按 x 在 from→to 之间插值 */
    public static void drawRoundedRectGradient(MatrixStack matrices, float x, float y, float width, float height, float radius, Color from, Color to, int seg) {
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        float r = Math.min(radius, Math.min(width, height) / 2.0f);
        // 与纯色版同款的两级外羽化：渐变形状一样有硬边台阶
        int featherRgb = Render2DUtil.mixRgb(from, to, 0.5f) & 0xFFFFFF;
        int featherAlpha = ((from == null ? 255 : from.getAlpha()) + (to == null ? 255 : to.getAlpha())) / 2;
        if (featherAlpha > 12 && r >= 1.5f) {
            int segFeather = Math.max(6, seg / 2);
            Render2DUtil.roundedRectRaw(matrices, x - 0.45f, y - 0.45f, width + 0.90f, height + 0.90f, r + 0.45f,
                    (int)(featherAlpha * 0.34f) << 24 | featherRgb, segFeather);
            Render2DUtil.roundedRectRaw(matrices, x - 0.90f, y - 0.90f, width + 1.80f, height + 1.80f, r + 0.90f,
                    (int)(featherAlpha * 0.15f) << 24 | featherRgb, segFeather);
        }
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        BufferBuilder buffer = Render2DUtil.open();
        Render2DUtil.rectTrianglesGradient(buffer, matrix, x + r, y, x + width - r, y + height, Render2DUtil.mixRgb(from, to, r / width), Render2DUtil.mixRgb(from, to, (width - r) / width));
        Render2DUtil.rectTrianglesGradient(buffer, matrix, x, y + r, x + r, y + height - r, Render2DUtil.mixRgb(from, to, 0.0f), Render2DUtil.mixRgb(from, to, r / width));
        Render2DUtil.rectTrianglesGradient(buffer, matrix, x + width - r, y + r, x + width, y + height - r, Render2DUtil.mixRgb(from, to, (width - r) / width), Render2DUtil.mixRgb(from, to, 1.0f));
        Render2DUtil.fanTrianglesGradient(buffer, matrix, x + r, y + r, r, 3.141592653589793, 4.71238898038469, seg, x, width, from, to);
        Render2DUtil.fanTrianglesGradient(buffer, matrix, x + width - r, y + r, r, 4.71238898038469, 6.283185307179586, seg, x, width, from, to);
        Render2DUtil.fanTrianglesGradient(buffer, matrix, x + width - r, y + height - r, r, 0.0, 1.5707963267948966, seg, x, width, from, to);
        Render2DUtil.fanTrianglesGradient(buffer, matrix, x + r, y + height - r, r, 1.5707963267948966, 3.141592653589793, seg, x, width, from, to);
        Render2DUtil.close(buffer);
    }

    /** 按 t 在 a→b 间线性插值出 ARGB（不产生临时对象） */
    private static int mixRgb(Color a, Color b, float t) {
        // 兜底：任何一端为 null 都不该让客户端崩在 Color.getRed() 上
        // （ColorSetting 已经保证不返回 null，但模块里仍可能直接传常量，例如 PinkTheme.HEADER_GRADIENT 在蓝白/玻璃主题下**故意为 null**）
        if (a == null && b == null) {
            return 0xFFFFFFFF;
        }
        if (a == null) {
            a = b;
        }
        if (b == null) {
            b = a;
        }
        float u = t < 0.0f ? 0.0f : (t > 1.0f ? 1.0f : t);
        int alpha = (int)((float)a.getAlpha() + (float)(b.getAlpha() - a.getAlpha()) * u);
        int red = (int)((float)a.getRed() + (float)(b.getRed() - a.getRed()) * u);
        int green = (int)((float)a.getGreen() + (float)(b.getGreen() - a.getGreen()) * u);
        int blue = (int)((float)a.getBlue() + (float)(b.getBlue() - a.getBlue()) * u);
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    public static void drawRightRoundedRect(MatrixStack matrices, float x, float y, float width, float height, float radius, Color c) {
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        if (radius <= 0.0f) {
            Render2DUtil.drawRect(matrices, x, y, width, height, c);
            return;
        }
        float r = Math.min(radius, Math.min(width, height) / 2.0f);
        int capR = Math.max(0, Math.min(255, (int)Math.round((double)c.getRed() * 0.85)));
        int capG = Math.max(0, Math.min(255, (int)Math.round((double)c.getGreen() * 0.85)));
        int capB = Math.max(0, Math.min(255, (int)Math.round((double)c.getBlue() * 0.85)));
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        BufferBuilder buffer = Render2DUtil.open();
        Render2DUtil.fanTriangles(buffer, matrix, x + width - r, y + height / 2.0f, r, 0.0, Math.PI * 2, 64, new Color(capR, capG, capB, c.getAlpha()).getRGB());
        Render2DUtil.rectTriangles(buffer, matrix, x, y, x + width - r, y + height, c.getRGB());
        if (height > 2.0f * r) {
            Render2DUtil.rectTriangles(buffer, matrix, x + width - r, y + r, x + width, y + height - r, c.getRGB());
        }
        Render2DUtil.fanTriangles(buffer, matrix, x + width - r, y + r, r, 4.71238898038469, 6.283185307179586, 48, c.getRGB());
        Render2DUtil.fanTriangles(buffer, matrix, x + width - r, y + height - r, r, 0.0, 1.5707963267948966, 48, c.getRGB());
        Render2DUtil.close(buffer);
    }

    /** 柔和投影：由外向内叠若干层递减透明度的圆角矩形模拟，越靠近主体越深。 */
    public static void drawDropShadow(MatrixStack matrices, float x, float y, float width, float height, float radius) {
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        // [第 19 轮] 3 层 × 1.6px 收到主体边上，看着像"描了一圈深色"；
        // 改成 4 层 × 2.4px、透明度更低，才是参考图那种"浮起来的柔和投影"。
        int layers = 4;
        for (int i = layers; i >= 1; --i) {
            float grow = (float)i * 2.4f;
            int alpha = 4 + (layers - i) * 4;
            // 投影色随主题：原来的暖灰压在浅色玻璃上会显脏（液态玻璃给的是冷调淡灰）
            Color shadow = team.tcp.mod.gui.PinkTheme.SHADOW;
            int sr = shadow == null ? 70 : shadow.getRed();
            int sg = shadow == null ? 55 : shadow.getGreen();
            int sb = shadow == null ? 65 : shadow.getBlue();
            Render2DUtil.drawRoundedRect(matrices, x - grow, y - grow + 2.0f, width + grow * 2.0f, height + grow * 2.0f, radius + grow, new Color(sr, sg, sb, alpha), 12);
        }
    }
}
