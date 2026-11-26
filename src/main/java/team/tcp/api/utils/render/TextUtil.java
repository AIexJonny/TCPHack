// 反编译来源：CFR 0.152
package team.tcp.api.utils.render;

import team.tcp.api.utils.Wrapper;
import team.tcp.core.impl.FontManager;
import java.awt.Color;
import java.util.Objects;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.client.util.Window;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;

public class TextUtil
implements Wrapper {
    public static final Matrix4f lastProjMat = new Matrix4f();
    public static final Matrix4f lastModMat = new Matrix4f();
    public static final Matrix4f lastWorldSpaceMatrix = new Matrix4f();

    public static float getWidth(String s) {
        return TextUtil.mc.textRenderer.getWidth(s);
    }

    public static float getHeight() {
        Objects.requireNonNull(TextUtil.mc.textRenderer);
        return 9.0f;
    }

    public static void drawStringWithScale(DrawContext drawContext, String text, float x, float y, int color, float scale) {
        MatrixStack matrixStack = drawContext.getMatrices();
        if (scale != 1.0f) {
            matrixStack.push();
            matrixStack.scale(scale, scale, 1.0f);
            if (scale > 1.0f) {
                matrixStack.translate(-x / scale, -y / scale, 0.0f);
            } else {
                matrixStack.translate(x / scale / 2.0f, y / scale / 2.0f, 0.0f);
            }
        }
        TextUtil.drawString(drawContext, text, x, y, color);
        matrixStack.pop();
    }

    public static void drawStringScale(DrawContext drawContext, String text, float x, float y, int color, float scale, boolean shadow) {
        MatrixStack matrixStack = drawContext.getMatrices();
        if (scale != 1.0f) {
            matrixStack.push();
            matrixStack.scale(scale, scale, 1.0f);
            if (scale > 1.0f) {
                matrixStack.translate(-x / scale, -y / scale, 0.0f);
            } else {
                matrixStack.translate(x / scale / 2.0f, y / scale / 2.0f, 0.0f);
            }
        }
        drawContext.drawText(TextUtil.mc.textRenderer, text, (int)x, (int)y, color, shadow);
        matrixStack.pop();
    }

    public static void drawString(DrawContext drawContext, String text, double x, double y, int color) {
        TextUtil.drawString(drawContext, text, x, y, color, false);
    }

    public static void drawString(DrawContext drawContext, String text, double x, double y, int color, boolean customFont) {
        TextUtil.drawString(drawContext, text, x, y, color, customFont, true);
    }

    public static void drawString(DrawContext drawContext, String text, double x, double y, int color, boolean customFont, boolean shadow) {
        // [性能] 文字（无论自绘字体还是原版字体）都带贴图，不是纯色批处理的几何；
        // 必须先提交攒下的矩形，否则它们是「后提交」的，会把字盖住。
        Render2DUtil.flushBatch();
        // 自定义字体不可用时自动退回原版字体：宁可字形不同，也不能让 HUD 渲染抛异常（整屏黑）
        if (customFont && FontManager.ui != null) {
            FontManager.ui.drawString(drawContext.getMatrices(), text, (double)((int)x), (double)((int)y), color, shadow);
        } else {
            drawContext.drawText(TextUtil.mc.textRenderer, text, (int)x, (int)y, color, shadow);
        }
    }

    public static void drawStringPulse(DrawContext drawContext, String text, double x, double y, Color startColor, Color endColor, double speed, int counter, boolean customFont) {
        char[] stringToCharArray = text.toCharArray();
        int index = 0;
        boolean color = false;
        String s = null;
        for (char c : stringToCharArray) {
            if (c == '\u00a7') {
                color = true;
                continue;
            }
            if (color) {
                s = c == 'r' ? null : "\u00a7" + c;
                color = false;
                continue;
            }
            ++index;
            if (s != null) {
                TextUtil.drawString(drawContext, s + c, x, y, startColor.getRGB(), customFont);
            } else {
                TextUtil.drawString(drawContext, String.valueOf(c), x, y, ColorUtil.pulseColor(startColor, endColor, index, counter, speed).getRGB(), customFont);
            }
            x += customFont && FontManager.ui != null ? (double)FontManager.ui.getWidth(String.valueOf(c)) : (double)TextUtil.mc.textRenderer.getWidth(String.valueOf(c));
        }
    }

    public static void drawStringPulse(DrawContext drawContext, String text, double x, double y, Color startColor, Color endColor, double speed, int counter, boolean customFont, boolean shadow) {
        char[] stringToCharArray = text.toCharArray();
        int index = 0;
        boolean color = false;
        String s = null;
        for (char c : stringToCharArray) {
            if (c == '\u00a7') {
                color = true;
                continue;
            }
            if (color) {
                s = c == 'r' ? null : "\u00a7" + c;
                color = false;
                continue;
            }
            ++index;
            if (s != null) {
                TextUtil.drawString(drawContext, s + c, x, y, startColor.getRGB(), customFont, shadow);
            } else {
                TextUtil.drawString(drawContext, String.valueOf(c), x, y, ColorUtil.pulseColor(startColor, endColor, index, counter, speed).getRGB(), customFont, shadow);
            }
            x += customFont && FontManager.ui != null ? (double)FontManager.ui.getWidth(String.valueOf(c)) : (double)TextUtil.mc.textRenderer.getWidth(String.valueOf(c));
        }
    }

    // [FPS 优化] 复用临时对象。原实现每次调用要 new int[4] + new Vector3f + new Vector4f + 2x new Matrix4f，
    // 而 ESP 每帧对每个可见实体都要调用（单个实体最多 8 次），一帧上千次小对象分配会推高 GC 频率。
    // 本方法只在渲染线程调用，静态复用无并发风险。
    private static final int[] VIEWPORT = new int[4];
    private static final Vector3f PROJECTED = new Vector3f();
    private static final Vector4f TRANSFORMED = new Vector4f();
    private static final Matrix4f MATRIX_PROJ = new Matrix4f();
    private static int cachedFramebufferW = -1;
    private static int cachedFramebufferH = -1;

    public static Vec3d worldSpaceToScreenSpace(Vec3d pos) {
        Camera camera = TextUtil.mc.getEntityRenderDispatcher().camera;
        Window window = TextUtil.mc.getWindow();
        int displayHeight = window.getHeight();
        // [FPS 优化] glGetIntegerv 是一次 GPU→CPU 同步查询，会打断渲染流水线；
        // 视口只有窗口尺寸变化时才会变，因此仅在 framebuffer 尺寸变化时重新查询一次。
        int framebufferW = window.getFramebufferWidth();
        int framebufferH = window.getFramebufferHeight();
        if (framebufferW != cachedFramebufferW || framebufferH != cachedFramebufferH) {
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT);
            cachedFramebufferW = framebufferW;
            cachedFramebufferH = framebufferH;
        }
        double deltaX = pos.x - camera.getPos().x;
        double deltaY = pos.y - camera.getPos().y;
        double deltaZ = pos.z - camera.getPos().z;
        TRANSFORMED.set((float)deltaX, (float)deltaY, (float)deltaZ, 1.0f).mul(lastWorldSpaceMatrix);
        MATRIX_PROJ.set(lastProjMat).mul(lastModMat).project(TRANSFORMED.x(), TRANSFORMED.y(), TRANSFORMED.z(), VIEWPORT, PROJECTED);
        double scaleFactor = window.getScaleFactor();
        return new Vec3d((double)PROJECTED.x / scaleFactor, (double)((float)displayHeight - PROJECTED.y) / scaleFactor, (double)PROJECTED.z);
    }
}

