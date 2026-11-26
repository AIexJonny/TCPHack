// 反编译来源：CFR 0.152
package team.tcp.api.utils.render;

import com.mojang.blaze3d.systems.RenderSystem;
import team.tcp.tcp;
import team.tcp.api.utils.Wrapper;

import java.awt.Color;
import java.util.ArrayList;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.text.StringVisitable;
import net.minecraft.text.Text;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public class Render3DUtil
implements Wrapper {

    // ==================== 世界空间帧级批处理 ====================
    //
    // 动机与 Render2DUtil 的 2D 批处理相同：HoleESP / ESP / BreakESP 这类模块是
    // 「每个方块一个填充 + 一个描边」，一帧几百个盒子就是上千次绘制调用，
    // 而这些模块的盒子数量正好随地形复杂度变化 —— 地形越复杂掉帧越狠。
    //
    // 这里用两个缓冲：填充（QUADS）与描边（DEBUG_LINES）。
    // 之所以不合并成一个：描边用的是 GL 线宽（1.5px，屏幕像素），
    // 换成世界空间的细长方体后粗细会随距离变化，观感就变了。所以描边必须留在 LINES 模式。
    // 代价是「本批内所有填充先画、描边后画」——对这类 ESP 来说描边本来就该压在填充上面。

    private static BufferBuilder quadBatch;
    private static BufferBuilder lineBatch;
    private static boolean batchActive;
    private static float batchLineWidth = -1.0f;
    /**
     * 缓冲里是否<b>真的写进过顶点</b>。
     *
     * <p>为什么必须有这个：{@code BufferBuilder.end()} 对<b>空缓冲</b>会抛
     * {@code IllegalStateException: BufferBuilder was empty}，直接崩客户端
     * （2026-10-03 21:17 的崩溃就是这么来的）。
     * 「缓冲被创建」和「缓冲里有顶点」是两件事 —— 只有后者才允许提交。
     */
    private static boolean quadDirty;
    private static boolean lineDirty;
    /**
     * 第三条批：<b>世界空间线段</b>（LINES 顶点格式 + 专用着色器）。
     *
     * <p>为什么不并进上面那两条：线段用的是 {@code VertexFormats.LINES}（顶点还带法线）
     * 与 {@code getRenderTypeLinesProgram}，顶点格式与着色器都不同，混不进 POSITION_COLOR 缓冲。
     *
     * <p>收益很大：Tracers / Trajectories 是「每段一次 begin+end+draw」，
     * 一条弹道 300 段就是 300 次绘制调用，而且每次都要先把纯色批 flush 掉 ——
     * 顺带把 ESP 的合批也打断了。并进来之后整条弹道只出 1 次。
     */
    private static BufferBuilder lineFmtBatch;
    private static boolean lineFmtDirty;
    private static float lineFmtWidth = 1.0f;
    /** beginBatch/endBatch 的嵌套深度（只有归零时才真正收尾） */
    private static int batchDepth;
    /** 空缓冲只报一次，避免刷屏 */
    private static boolean reportedEmptyBuffer;
    /**
     * 当前攒下的<b>填充</b>几何期望的剔除状态。
     *
     * <p>为什么必须单独记：同一批里两类填充的剔除要求不同 ——
     * draw3DBox 的填充依赖环境剔除状态（原实现从不设置它），
     * 而 drawFadeFill 明确 disableCull。混在一起会让其中一类的正反面渲染结果变化，
     * 所以要求不同时先提交。
     */
    private static boolean batchCullDisabled;
    /** 进入批处理窗口时的环境剔除状态（draw3DBox 的填充「不设置」= 沿用这个） */
    private static boolean ambientCullDisabled;

    /**
     * 总开关（由 {@code ClientSetting → BatchRender} 每帧同步）。
     *
     * <p>关掉后 {@link #beginBatch()} 只累加深度、不进入批处理模式，
     * 所有 3D 图元立刻走**原有路径** —— 含每个盒子各自设置 GL 状态、填充与描边按原顺序交替。
     * 这是给业主做 A/B 的回退阀。
     */
    private static boolean batchAllowed = true;

    public static void setBatchAllowed(boolean allowed) {
        batchAllowed = allowed;
    }

    /** 开启世界空间批处理窗口（模块循环用）。 */
    public static void beginBatch() {
        // 用计数而不是布尔：万一嵌套渲染，内层 endBatch 不该把外层的窗口关掉
        ++batchDepth;
        if (batchActive || !batchAllowed) {
            return;
        }
        batchActive = true;
        batchLineWidth = -1.0f;
        quadDirty = false;
        lineDirty = false;
        lineFmtDirty = false;
        lineFmtWidth = 1.0f;
        // 一次 GL 查询换整帧的正确性：draw3DBox 的填充从不设置剔除状态，等于沿用环境值
        ambientCullDisabled = !org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_CULL_FACE);
        batchCullDisabled = ambientCullDisabled;
    }

    /** 提交当前攒下的几何。任何「非本类」的绘制（文字、模型、自定义着色器）之前必须先调它。 */
    public static void flushBatch() {
        BufferBuilder quads = quadBatch;
        boolean quadsReady = quadDirty;
        quadBatch = null;
        quadDirty = false;
        if (quads != null && quadsReady) {
            RenderSystem.enableBlend();
            RenderSystem.disableDepthTest();
            if (batchCullDisabled) {
                RenderSystem.disableCull();
            } else {
                RenderSystem.enableCull();
            }
            RenderSystem.setShader(GameRenderer::getPositionColorProgram);
            Render3DUtil.drawSafely(quads);
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        } else if (quads != null) {
            Render3DUtil.reportEmptyBuffer();
        }
        BufferBuilder lines = lineBatch;
        boolean linesReady = lineDirty;
        lineBatch = null;
        lineDirty = false;
        if (lines != null && linesReady) {
            RenderSystem.enableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.setShader(GameRenderer::getPositionColorProgram);
            RenderSystem.lineWidth(batchLineWidth <= 0.0f ? 1.5f : batchLineWidth);
            Render3DUtil.drawSafely(lines);
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        } else if (lines != null) {
            Render3DUtil.reportEmptyBuffer();
        }
        BufferBuilder lineFmt = lineFmtBatch;
        boolean lineFmtReady = lineFmtDirty;
        lineFmtBatch = null;
        lineFmtDirty = false;
        if (lineFmt != null && lineFmtReady) {
            RenderSystem.enableBlend();
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getRenderTypeLinesProgram);
            RenderSystem.lineWidth(lineFmtWidth <= 0.0f ? 1.0f : lineFmtWidth);
            Render3DUtil.drawSafely(lineFmt);
            RenderSystem.lineWidth(1.0f);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        } else if (lineFmt != null) {
            Render3DUtil.reportEmptyBuffer();
        }
    }

    /**
     * 提交一个缓冲，并把「空缓冲」这种致命情况降级成「这一帧少画一点」。
     *
     * <p>{@code end()} 对空缓冲会抛 {@code IllegalStateException}，而渲染线程上的异常 = 客户端崩溃。
     * 这里的 try/catch 是<b>最后一道保险</b>：真正的防线是上面的 dirty 标记，
     * 正常情况下永远不会走到 catch 里。
     */
    private static void drawSafely(BufferBuilder buffer) {
        try {
            // [致命 bug 修复·2026-10-03] 这一行曾被脚本化替换误改成 Render3DUtil.drawSafely(buffer)
            // —— 自己调自己、无基线条件 → 只要开着任意 3D 盒子模块，第一帧就 StackOverflowError
            // （Error 不是 Exception，catch 兜不住）。评审报告 R-01 抓到的就是它。
            // 重建后务必用 javap 复核本方法体内是 invokestatic BufferRenderer.drawWithGlobalProgram。
            BufferRenderer.drawWithGlobalProgram((BuiltBuffer)buffer.end());
        } catch (IllegalStateException e) {
            Render3DUtil.reportEmptyBuffer();
        }
    }

    /** 空缓冲只报一次（带堆栈），方便定位是谁开了缓冲却没写顶点 */
    private static void reportEmptyBuffer() {
        if (reportedEmptyBuffer) {
            return;
        }
        reportedEmptyBuffer = true;
        System.err.println("[tcp] Render3DUtil: 检测到空批缓冲，已跳过提交（不会崩溃，但这一帧会少画一部分）");
        new Throwable("[tcp] empty batch buffer trace").printStackTrace();
    }

    /** 结束窗口。必须与 beginBatch 成对（建议 try/finally）。 */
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

    /**
     * 取填充缓冲（批处理中复用，否则新建一次性缓冲）。
     *
     * @param cullDisabled 本批填充是否要关剔除；与已攒下的不一致时先提交
     */
    private static BufferBuilder openQuads(boolean cullDisabled) {
        if (batchActive) {
            if (quadBatch != null && batchCullDisabled != cullDisabled) {
                Render3DUtil.flushBatch();
            }
            batchCullDisabled = cullDisabled;
            if (quadBatch == null) {
                quadBatch = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            }
            return quadBatch;
        }
        return Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
    }

    /** 取描边缓冲；线宽变化时必须先提交（线宽是提交时生效的全局状态）。 */
    private static BufferBuilder openLines(float lineWidth) {
        if (batchActive) {
            if (lineBatch != null && batchLineWidth != lineWidth) {
                Render3DUtil.flushBatch();
            }
            batchLineWidth = lineWidth;
            if (lineBatch == null) {
                lineBatch = Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
            }
            return lineBatch;
        }
        return Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
    }

    private static void closeQuads(BufferBuilder buffer) {
        if (buffer == quadBatch) {
            Render3DUtil.quadDirty = true;
            return;
        }
        Render3DUtil.drawSafely(buffer);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
    }

    private static void closeLines(BufferBuilder buffer) {
        if (buffer == lineBatch) {
            Render3DUtil.lineDirty = true;
            return;
        }
        Render3DUtil.drawSafely(buffer);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
    }

    public static void endBuilding(BufferBuilder bb) {
        Render3DUtil.drawSafely(bb);
    }

    /** 3D 文字复用的分配器与消费者（懒创建；只在渲染线程使用） */
    private static BufferAllocator textAllocator;
    private static VertexConsumerProvider.Immediate textImmediate;

    /**
     * 取 3D 文字用的 Immediate。
     *
     * <p>为什么要复用：{@code drawText3D} 是「每实体每帧」调用（名牌、伤害数字），
     * 每次新建一个 {@code BufferAllocator} 又不关闭 = 直接内存泄漏。
     * 复用一个 Immediate 与原版 {@code DrawContext} 的做法一致 —— 它也是建一次、反复 draw。
     */
    private static VertexConsumerProvider.Immediate textImmediate() {
        if (textAllocator == null) {
            textAllocator = new BufferAllocator(1536);
        }
        if (textImmediate == null) {
            textImmediate = VertexConsumerProvider.immediate(textAllocator);
        }
        return textImmediate;
    }

    public static MatrixStack matrixFrom(double x, double y, double z) {
        MatrixStack matrices = new MatrixStack();
        Camera camera = Render3DUtil.mc.gameRenderer.getCamera();
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180.0f));
        matrices.translate(x - camera.getPos().x, y - camera.getPos().y, z - camera.getPos().z);
        return matrices;
    }

    public static void drawText3D(String text, Vec3d vec3d, Color color) {
        Render3DUtil.drawText3D(Text.of((String)text), vec3d.x, vec3d.y, vec3d.z, 0.0, 0.0, 1.0, color.getRGB());
    }

    public static void drawText3D(String text, Vec3d vec3d, int color) {
        Render3DUtil.drawText3D(Text.of((String)text), vec3d.x, vec3d.y, vec3d.z, 0.0, 0.0, 1.0, color);
    }

    public static void drawText3D(Text text, Vec3d vec3d, double offX, double offY, double scale, Color color) {
        Render3DUtil.drawText3D(text, vec3d.x, vec3d.y, vec3d.z, offX, offY, scale, color.getRGB());
    }

    public static void drawText3D(Text text, double x, double y, double z, double offX, double offY, double scale, int color) {
        // 文字走原版文字渲染器（自带 Immediate 缓冲），必须先提交批处理几何
        Render3DUtil.flushBatch();
        RenderSystem.disableDepthTest();
        MatrixStack matrices = Render3DUtil.matrixFrom(x, y, z);
        Camera camera = Render3DUtil.mc.gameRenderer.getCamera();
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-camera.getYaw()));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        RenderSystem.enableBlend();
        matrices.translate(offX, offY, 0.0);
        matrices.scale(-0.025f * (float)scale, -0.025f * (float)scale, 1.0f);
        int halfWidth = Render3DUtil.mc.textRenderer.getWidth((StringVisitable)text) / 2;
        // [修复·资源泄漏] 原来是 VertexConsumerProvider.immediate(new BufferAllocator(1536)) 且从不 close ——
        // 名牌/伤害文字是「每实体每帧一次」，等于每秒泄漏上千块直接内存（GC 压力 + 直接内存膨胀）。
        // 改成全局复用一个 Immediate（与 DrawContext 的做法一致：同一个 Immediate 反复 draw 是允许的）。
        VertexConsumerProvider.Immediate immediate = Render3DUtil.textImmediate();
        Render3DUtil.mc.textRenderer.draw(text.getString(), (float)(-halfWidth), 0.0f, -1, true, matrices.peek().getPositionMatrix(), (VertexConsumerProvider)immediate, TextRenderer.TextLayerType.SEE_THROUGH, 0, 0xF000F0);
        immediate.draw();
        Render3DUtil.mc.textRenderer.draw(text.copy(), (float)(-halfWidth), 0.0f, color, false, matrices.peek().getPositionMatrix(), (VertexConsumerProvider)immediate, TextRenderer.TextLayerType.SEE_THROUGH, 0, 0xF000F0);
        immediate.draw();
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
    }

    public static void drawFill(MatrixStack matrixStack, Box bb, Color fillColor) {
        Render3DUtil.draw3DBox(matrixStack, bb, fillColor, new Color(0, 0, 0, 0), false, true);
    }

    public static void drawBox(MatrixStack matrixStack, Box bb, Color outlineColor) {
        Render3DUtil.draw3DBox(matrixStack, bb, new Color(0, 0, 0, 0), outlineColor, true, false);
    }

    public static void drawBox(MatrixStack matrixStack, Box bb, Color outlineColor, float lineWidth) {
        Render3DUtil.draw3DBox(matrixStack, bb, new Color(0, 0, 0, 0), outlineColor, true, false, lineWidth);
    }

    public static void draw3DBox(MatrixStack matrixStack, Box box, Color fillColor, Color outlineColor) {
        Render3DUtil.draw3DBox(matrixStack, box, fillColor, outlineColor, true, true);
    }

    public static void draw3DBox(MatrixStack matrixStack, Box box, Color fillColor, Color outlineColor, boolean outline, boolean fill) {
        Render3DUtil.draw3DBox(matrixStack, box, fillColor, outlineColor, outline, fill, 1.5f);
    }

    public static void draw3DBox(MatrixStack matrixStack, Box box, Color fillColor, Color outlineColor, boolean outline, boolean fill, float lineWidth) {
        BufferBuilder bufferBuilder;
        float colorBlue;
        float g;
        float r;
        float colorAlpha;
        box = box.offset(Render3DUtil.mc.gameRenderer.getCamera().getPos().negate());
        // [性能] 批处理窗口内不再逐盒子设置 GL 状态（一帧几百个盒子就是几百次多余状态调用），
        // 状态统一由 flushBatch 设置。窗口外保持原样。
        if (!batchActive) {
            RenderSystem.enableBlend();
            RenderSystem.disableDepthTest();
        }
        Matrix4f matrix = matrixStack.peek().getPositionMatrix();
        if (outline) {
            colorAlpha = (float)outlineColor.getAlpha() / 255.0f;
            r = (float)outlineColor.getRed() / 255.0f;
            g = (float)outlineColor.getGreen() / 255.0f;
            colorBlue = (float)outlineColor.getBlue() / 255.0f;
            RenderSystem.setShader(GameRenderer::getPositionColorProgram);
            RenderSystem.lineWidth((float)lineWidth);
            bufferBuilder = Render3DUtil.openLines((float)lineWidth);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            Render3DUtil.closeLines(bufferBuilder);
        }
        if (fill) {
            colorAlpha = (float)fillColor.getAlpha() / 255.0f;
            r = (float)fillColor.getRed() / 255.0f;
            g = (float)fillColor.getGreen() / 255.0f;
            colorBlue = (float)fillColor.getBlue() / 255.0f;
            RenderSystem.setShader(GameRenderer::getPositionColorProgram);
            bufferBuilder = Render3DUtil.openQuads(Render3DUtil.ambientCullDisabled);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.maxX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.minY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.maxZ).color(r, g, colorBlue, colorAlpha);
            bufferBuilder.vertex(matrix, (float)box.minX, (float)box.maxY, (float)box.minZ).color(r, g, colorBlue, colorAlpha);
            Render3DUtil.closeQuads(bufferBuilder);
        }
        if (!batchActive) {
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        }
    }

    public static void drawFadeFill(MatrixStack stack, Box box, Color c, Color c1) {
        if (!batchActive) {
            RenderSystem.enableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.disableCull();
        }
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BufferBuilder buffer = Render3DUtil.openQuads(true);
        Matrix4f posMatrix = stack.peek().getPositionMatrix();
        float minX = (float)(box.minX - Render3DUtil.mc.getEntityRenderDispatcher().camera.getPos().getX());
        float minY = (float)(box.minY - Render3DUtil.mc.getEntityRenderDispatcher().camera.getPos().getY());
        float minZ = (float)(box.minZ - Render3DUtil.mc.getEntityRenderDispatcher().camera.getPos().getZ());
        float maxX = (float)(box.maxX - Render3DUtil.mc.getEntityRenderDispatcher().camera.getPos().getX());
        float maxY = (float)(box.maxY - Render3DUtil.mc.getEntityRenderDispatcher().camera.getPos().getY());
        float maxZ = (float)(box.maxZ - Render3DUtil.mc.getEntityRenderDispatcher().camera.getPos().getZ());
        buffer.vertex(posMatrix, minX, minY, minZ).color(c.getRGB());
        buffer.vertex(posMatrix, maxX, minY, minZ).color(c.getRGB());
        buffer.vertex(posMatrix, maxX, minY, maxZ).color(c.getRGB());
        buffer.vertex(posMatrix, minX, minY, maxZ).color(c.getRGB());
        buffer.vertex(posMatrix, minX, minY, minZ).color(c.getRGB());
        buffer.vertex(posMatrix, minX, maxY, minZ).color(c1.getRGB());
        buffer.vertex(posMatrix, maxX, maxY, minZ).color(c1.getRGB());
        buffer.vertex(posMatrix, maxX, minY, minZ).color(c.getRGB());
        buffer.vertex(posMatrix, maxX, minY, minZ).color(c.getRGB());
        buffer.vertex(posMatrix, maxX, maxY, minZ).color(c1.getRGB());
        buffer.vertex(posMatrix, maxX, maxY, maxZ).color(c1.getRGB());
        buffer.vertex(posMatrix, maxX, minY, maxZ).color(c.getRGB());
        buffer.vertex(posMatrix, minX, minY, maxZ).color(c.getRGB());
        buffer.vertex(posMatrix, maxX, minY, maxZ).color(c.getRGB());
        buffer.vertex(posMatrix, maxX, maxY, maxZ).color(c1.getRGB());
        buffer.vertex(posMatrix, minX, maxY, maxZ).color(c1.getRGB());
        buffer.vertex(posMatrix, minX, minY, minZ).color(c.getRGB());
        buffer.vertex(posMatrix, minX, minY, maxZ).color(c.getRGB());
        buffer.vertex(posMatrix, minX, maxY, maxZ).color(c1.getRGB());
        buffer.vertex(posMatrix, minX, maxY, minZ).color(c1.getRGB());
        buffer.vertex(posMatrix, minX, maxY, minZ).color(c1.getRGB());
        buffer.vertex(posMatrix, minX, maxY, maxZ).color(c1.getRGB());
        buffer.vertex(posMatrix, maxX, maxY, maxZ).color(c1.getRGB());
        buffer.vertex(posMatrix, maxX, maxY, minZ).color(c1.getRGB());
        Render3DUtil.closeQuads(buffer);
        if (!batchActive) {
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    public static void drawLine(Vec3d start, Vec3d end, Color color) {
        Render3DUtil.drawLine(start.x, start.getY(), start.z, end.getX(), end.getY(), end.getZ(), color, 1.0f);
    }

    /**
     * 与上面同义，但直接吃 ARGB。
     *
     * <p><b>为什么要这个重载</b>：Trajectories 每帧要把几百段线重放一遍，
     * 原写法每段都要 {@code new Color(argb, true)} —— 一帧几百个小对象，
     * 在 144Hz 下就是每秒几万个，直接制造 GC 抖动（表现为「帧率一会 100 一会 30」）。
     * 缓存里本来就存的是 ARGB，没必要再包一层。
     */
    public static void drawLine(double x1, double y1, double z1, double x2, double y2, double z2, int argb, float width) {
        if (batchActive) {
            if (lineFmtBatch != null && lineFmtWidth != width) {
                Render3DUtil.flushBatch();
            }
            lineFmtWidth = width;
            if (lineFmtBatch == null) {
                lineFmtBatch = Tessellator.getInstance().begin(VertexFormat.DrawMode.LINES, VertexFormats.LINES);
            }
            // 复用同一个 MatrixStack：matrixFrom 每段都会 new 一个（几百段/帧）
            Render3DUtil.setScratchMatrix(x1, y1, z1);
            Render3DUtil.vertexLineArgb(SCRATCH_MATRIX, lineFmtBatch, 0.0, 0.0, 0.0, (float)(x2 - x1), (float)(y2 - y1), (float)(z2 - z1), argb);
            lineFmtDirty = true;
            return;
        }
        Render3DUtil.drawLine(x1, y1, z1, x2, y2, z2, new Color(argb, true), width);
    }

    /** 复用的矩阵栈（矩阵在写入顶点时就被烘焙，所以复用一个实例是安全的） */
    private static final MatrixStack SCRATCH_MATRIX = new MatrixStack();

    private static void setScratchMatrix(double x, double y, double z) {
        Camera camera = Render3DUtil.mc.gameRenderer.getCamera();
        Matrix4f m = SCRATCH_MATRIX.peek().getPositionMatrix();
        m.identity();
        m.rotateX((float)Math.toRadians(camera.getPitch()));
        m.rotateY((float)Math.toRadians(camera.getYaw() + 180.0f));
        m.translate((float)(x - camera.getPos().x), (float)(y - camera.getPos().y), (float)(z - camera.getPos().z));
    }

    /** 与 {@link #vertexLine} 同义，但直接吃 ARGB（省掉每段一个 Color） */
    private static void vertexLineArgb(MatrixStack matrices, VertexConsumer buffer, double x1, double y1, double z1, double x2, double y2, double z2, int argb) {
        Matrix4f model = matrices.peek().getPositionMatrix();
        MatrixStack.Entry entry = matrices.peek();
        Vector3f normalVec = Render3DUtil.getNormal((float)x1, (float)y1, (float)z1, (float)x2, (float)y2, (float)z2);
        int a = argb >>> 24 & 0xFF;
        int r = argb >> 16 & 0xFF;
        int g = argb >> 8 & 0xFF;
        int b = argb & 0xFF;
        buffer.vertex(model, (float)x1, (float)y1, (float)z1).color(r, g, b, a).normal(entry, normalVec.x(), normalVec.y(), normalVec.z());
        buffer.vertex(model, (float)x2, (float)y2, (float)z2).color(r, g, b, a).normal(entry, normalVec.x(), normalVec.y(), normalVec.z());
    }

    public static void drawLine(double x1, double y1, double z1, double x2, double y2, double z2, Color color, float width) {
        if (batchActive) {
            // [性能·第 10 轮] 布料化的线段：整条弹道/所有追踪线合并成 1 次绘制调用。
            // 线宽是提交时生效的全局状态，变了就先提交。
            if (lineFmtBatch != null && lineFmtWidth != width) {
                Render3DUtil.flushBatch();
            }
            lineFmtWidth = width;
            if (lineFmtBatch == null) {
                lineFmtBatch = Tessellator.getInstance().begin(VertexFormat.DrawMode.LINES, VertexFormats.LINES);
            }
            MatrixStack matrices = Render3DUtil.matrixFrom(x1, y1, z1);
            Render3DUtil.vertexLine(matrices, (VertexConsumer)lineFmtBatch, 0.0, 0.0, 0.0, (float)(x2 - x1), (float)(y2 - y1), (float)(z2 - z1), color);
            lineFmtDirty = true;
            return;
        }
        // 窗口外：保持原有「每次一条线一次绘制」的行为
        Render3DUtil.flushBatch();
        RenderSystem.enableBlend();
        MatrixStack matrices = Render3DUtil.matrixFrom(x1, y1, z1);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getRenderTypeLinesProgram);
        RenderSystem.lineWidth((float)width);
        BufferBuilder buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.LINES, VertexFormats.LINES);
        Render3DUtil.vertexLine(matrices, (VertexConsumer)buffer, 0.0, 0.0, 0.0, (float)(x2 - x1), (float)(y2 - y1), (float)(z2 - z1), color);
        Render3DUtil.drawSafely(buffer);
        RenderSystem.enableCull();
        RenderSystem.lineWidth((float)1.0f);
        RenderSystem.disableBlend();
    }

    public static void vertexLine(MatrixStack matrices, VertexConsumer buffer, double x1, double y1, double z1, double x2, double y2, double z2, Color lineColor) {
        Matrix4f model = matrices.peek().getPositionMatrix();
        MatrixStack.Entry entry = matrices.peek();
        Vector3f normalVec = Render3DUtil.getNormal((float)x1, (float)y1, (float)z1, (float)x2, (float)y2, (float)z2);
        buffer.vertex(model, (float)x1, (float)y1, (float)z1).color(lineColor.getRed(), lineColor.getGreen(), lineColor.getBlue(), lineColor.getAlpha()).normal(entry, normalVec.x(), normalVec.y(), normalVec.z());
        buffer.vertex(model, (float)x2, (float)y2, (float)z2).color(lineColor.getRed(), lineColor.getGreen(), lineColor.getBlue(), lineColor.getAlpha()).normal(entry, normalVec.x(), normalVec.y(), normalVec.z());
    }

    public static Vector3f getNormal(float x1, float y1, float z1, float x2, float y2, float z2) {
        float xNormal = x2 - x1;
        float yNormal = y2 - y1;
        float zNormal = z2 - z1;
        float normalSqrt = MathHelper.sqrt((float)(xNormal * xNormal + yNormal * yNormal + zNormal * zNormal));
        return new Vector3f(xNormal / normalSqrt, yNormal / normalSqrt, zNormal / normalSqrt);
    }

    public static void drawTargetEsp(MatrixStack stack, @NotNull Entity target, Color color) {
        int j;
        ArrayList<Vec3d> vecs = new ArrayList<Vec3d>();
        ArrayList<Vec3d> vecs1 = new ArrayList<Vec3d>();
        ArrayList<Vec3d> vecs2 = new ArrayList<Vec3d>();
        double x = target.prevX + (target.getX() - target.prevX) * (double)Render3DUtil.getTickDelta() - Render3DUtil.mc.getEntityRenderDispatcher().camera.getPos().getX();
        double y = target.prevY + (target.getY() - target.prevY) * (double)Render3DUtil.getTickDelta() - Render3DUtil.mc.getEntityRenderDispatcher().camera.getPos().getY();
        double z = target.prevZ + (target.getZ() - target.prevZ) * (double)Render3DUtil.getTickDelta() - Render3DUtil.mc.getEntityRenderDispatcher().camera.getPos().getZ();
        double height = target.getHeight();
        for (int i = 0; i <= 361; ++i) {
            double v = Math.sin(Math.toRadians(i));
            double u = Math.cos(Math.toRadians(i));
            Vec3d vec = new Vec3d((double)((float)(u * 0.5)), height, (double)((float)(v * 0.5)));
            vecs.add(vec);
            double v1 = Math.sin(Math.toRadians((i + 120) % 360));
            double u1 = Math.cos(Math.toRadians(i + 120) % 360.0);
            Vec3d vec1 = new Vec3d((double)((float)(u1 * 0.5)), height, (double)((float)(v1 * 0.5)));
            vecs1.add(vec1);
            double v2 = Math.sin(Math.toRadians((i + 240) % 360));
            double u2 = Math.cos(Math.toRadians((i + 240) % 360));
            Vec3d vec2 = new Vec3d((double)((float)(u2 * 0.5)), height, (double)((float)(v2 * 0.5)));
            vecs2.add(vec2);
            height -= (double)0.004f;
        }
        stack.push();
        stack.translate(x, y, z);
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BufferBuilder bufferBuilder = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);
        Matrix4f matrix = stack.peek().getPositionMatrix();
        for (j = 0; j < vecs.size() - 1; ++j) {
            float alpha = 1.0f - ((float)j + (float)(System.currentTimeMillis() - tcp.initTime) / 5.0f) % 360.0f / 60.0f;
            bufferBuilder.vertex(matrix, (float)((Vec3d)vecs.get((int)j)).x, (float)((Vec3d)vecs.get((int)j)).y, (float)((Vec3d)vecs.get((int)j)).z).color(ColorUtil.injectAlpha(ColorUtil.pulseColor(color, (int)((float)j / 20.0f), 10, 1.0), (int)(alpha * 255.0f)).getRGB());
            bufferBuilder.vertex(matrix, (float)((Vec3d)vecs.get((int)(j + 1))).x, (float)((Vec3d)vecs.get((int)(j + 1))).y + 0.1f, (float)((Vec3d)vecs.get((int)(j + 1))).z).color(ColorUtil.injectAlpha(ColorUtil.pulseColor(color, (int)((float)j / 20.0f), 10, 1.0), (int)(alpha * 255.0f)).getRGB());
        }
        Render3DUtil.endBuilding(bufferBuilder);
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        bufferBuilder = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);
        for (j = 0; j < vecs1.size() - 1; ++j) {
            float alpha = 1.0f - ((float)j + (float)(System.currentTimeMillis() - tcp.initTime) / 5.0f) % 360.0f / 60.0f;
            bufferBuilder.vertex(matrix, (float)((Vec3d)vecs1.get((int)j)).x, (float)((Vec3d)vecs1.get((int)j)).y, (float)((Vec3d)vecs1.get((int)j)).z).color(ColorUtil.injectAlpha(ColorUtil.pulseColor(color, (int)((float)j / 20.0f), 10, 1.0), (int)(alpha * 255.0f)).getRGB());
            bufferBuilder.vertex(matrix, (float)((Vec3d)vecs1.get((int)(j + 1))).x, (float)((Vec3d)vecs1.get((int)(j + 1))).y + 0.1f, (float)((Vec3d)vecs1.get((int)(j + 1))).z).color(ColorUtil.injectAlpha(ColorUtil.pulseColor(color, (int)((float)j / 20.0f), 10, 1.0), (int)(alpha * 255.0f)).getRGB());
        }
        Render3DUtil.endBuilding(bufferBuilder);
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        bufferBuilder = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);
        for (j = 0; j < vecs2.size() - 1; ++j) {
            float alpha = 1.0f - ((float)j + (float)(System.currentTimeMillis() - tcp.initTime) / 5.0f) % 360.0f / 60.0f;
            bufferBuilder.vertex(matrix, (float)((Vec3d)vecs2.get((int)j)).x, (float)((Vec3d)vecs2.get((int)j)).y, (float)((Vec3d)vecs2.get((int)j)).z).color(ColorUtil.injectAlpha(ColorUtil.pulseColor(color, (int)((float)j / 20.0f), 10, 1.0), (int)(alpha * 255.0f)).getRGB());
            bufferBuilder.vertex(matrix, (float)((Vec3d)vecs2.get((int)(j + 1))).x, (float)((Vec3d)vecs2.get((int)(j + 1))).y + 0.1f, (float)((Vec3d)vecs2.get((int)(j + 1))).z).color(ColorUtil.injectAlpha(ColorUtil.pulseColor(color, (int)((float)j / 20.0f), 10, 1.0), (int)(alpha * 255.0f)).getRGB());
        }
        Render3DUtil.endBuilding(bufferBuilder);
        RenderSystem.enableCull();
        stack.translate(-x, -y, -z);
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        stack.pop();
    }

    public static float getTickDelta() {
        return mc.getRenderTickCounter().getTickDelta(true);
    }
}

