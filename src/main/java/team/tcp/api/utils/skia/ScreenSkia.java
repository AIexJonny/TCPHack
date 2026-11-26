// F:/TCPHack/src/main/java/team/tcp/api/utils/skia/ScreenSkia.java
package team.tcp.api.utils.skia;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import team.tcp.api.utils.render.Render2DUtil;

import java.awt.Color;

/**
 * 通用界面的 Skia 外壳（ClickGUI、HUD 面板都走它）。
 *
 * <p>思路是"每个界面可以推自己的主题参数"：
 * ClickGUI 的 {@code backGround / hoverColor / radius / backgroundAlpha} 等通过
 * {@link #pushTheme} 覆盖进 {@link SkiaTheme}，绘制代码只需调 {@link #chrome}。
 *
 * <pre>
 *   // 帧首（背景等批处理已提交之后）
 *   ScreenSkia.begin(context, backGroundArgb, hoverArgb, accentArgb, radius, rowHeight);
 *   // 期间：所有圆角绘制改用 ScreenSkia.chrome / outline / card
 *   // 帧末
 *   ScreenSkia.end();
 * </pre>
 *
 * <p><b>三条铁律</b>：一帧只 begin/end 一次；{@link #begin} 内部会先 {@code context.draw()}
 * 把 MC 的批处理刷出去（否则 Skia 内容会被稍后 flush 的背景盖住）；任何异常或原生库缺失
 * 都自动回退 {@link Render2DUtil}，界面永远不会消失。
 */
public final class ScreenSkia {

    /**
     * 屏幕层（ClickGUI）是否启用 Skia。
     *
     * <p><b>2026-10-11 实测回归后关闭</b>：这些屏幕是「MCQ 批处理 + Skia 立刻落盘」混用的结构，
     * 实测症状是 ClickGUI 的分类栏/面板底整块消失 ——
     * 批处理的延迟提交与 Skia 的立即提交互相覆盖，靠插桩调顺序补不干净。
     *
     * <p>灵动岛与 HUD 不受影响：灵动岛本来就是一整帧纯 Skia，HUD 有独立会话。
     * 正确的修法是像 {@code IslandSkia} 那样「整个屏幕一次 Skia 画完」，不再与批处理混用，
     * 所以先把这个开关关掉回到已知good的通路，等那一步做完再打开。
     */
    public static final boolean SCREENS_ENABLED = false;

    private static MatrixStack matrices;
    private static boolean active;
    private static boolean failed;
    private static long lastBeginNanos;

    private ScreenSkia() {
    }

    public static boolean begin(DrawContext context) {
        return begin(context, 0, 0, 0, 0.0f, 0.0f);
    }

    /**
     * 帧首调用一次。
     *
     * @param panelBg     面板底色（0 = 用主题默认）
     * @param hoverColor  悬停底色（0 = 用主题默认）
     * @param accentColor 强调色（0 = 用主题默认）
     * @param radius      面板圆角（&lt;=0 = 用主题默认）
     * @param rowHeight   行高（&lt;=0 = 用主题默认）
     */
    public static boolean begin(DrawContext context, int panelBg, int hoverColor, int accentColor, float radius, float rowHeight) {
        matrices = context != null ? context.getMatrices() : null;
        active = false;
        if (!SCREENS_ENABLED || failed || matrices == null || !SkiaContext.isAvailable()) {
            return false;
        }
        try {
            // 批处理先落地：DrawContext 的绘制是延迟提交的，不刷出去 Skia 会被覆盖
            context.draw();
            SkiaTheme.syncFromTheme();
            SkiaTheme.apply(panelBg, hoverColor, accentColor, radius, rowHeight);
            if (!SkiaContext.beginFrame()) {
                return false;
            }
            SkiaContext.pushGlState();
            active = true;
            lastBeginNanos = System.nanoTime();
        } catch (Throwable t) {
            failed = true;
            active = false;
            System.err.println("[tcp Client] 界面 Skia 初始化失败，回退原通路: " + t);
        }
        return active;
    }

    /** 帧末调用一次（与 {@link #begin} 配对）。 */
    public static void end() {
        if (!active) {
            return;
        }
        active = false;
        try {
            SkiaContext.popGlState();
        } catch (Throwable ignored) {
        }
    }

    public static boolean active() {
        return active;
    }

    /**
     * 能不能起一个 Skia 帧（探针通过且没被标记失败）。
     *
     * <p>用途：调用方要决定"是否提前把 MCQ 的批处理窗口收口"时必须先问这个 ——
     * 收了口又起不了 Skia 帧，回退通路就没有活着的批处理可用了。
     */
    public static boolean ready() {
        // SCREENS_ENABLED=false 时整条屏幕层 Skia 通路都不启用：调用方不碰批处理窗口，
        // 所有 chrome/outline 自动回退 Render2DUtil —— 与迁移前完全一致。
        return SCREENS_ENABLED && !failed && SkiaContext.isAvailable();
    }

    /* ==================== 形状（自动分流） ==================== */

    /**
     * 局部坐标版：把"已经 push/translate/scale 过的 MatrixStack 局部坐标"换算成 Skia 的屏幕坐标。
     *
     * <p>HUD 面板几乎都是 <code>matrices.translate(...)</code> 之后用局部坐标画（例如
     * <code>panelX = -pad</code>）—— Skia 不读矩阵栈，所以这里从矩阵里取出平移与缩放自己换算。
     * 回退通路直接用原矩阵栈，行为与改动前一致。
     */
    public static void chromeLocal(float x, float y, float w, float h, float radius, int argb) {
        if (w <= 0.0f || h <= 0.0f) {
            return;
        }
        if (!active) {
            if (matrices != null) {
                Render2DUtil.drawRoundedRect(matrices, x, y, w, h, radius, new Color(argb, true));
            }
            return;
        }
        try {
            org.joml.Matrix4f m = matrices.peek().getPositionMatrix();
            float tx = m.m30();
            float ty = m.m31();
            float sx = m.m00();
            float sy = m.m11();
            float s = Math.min(sx, sy);
            Skia.roundedRect(tx + x * sx, ty + y * sy, w * sx, h * sy, radius * s, argb);
        } catch (Throwable ignored) {
        }
    }

    public static void chrome(float x, float y, float w, float h, float radius, int argb) {
        if (w <= 0.0f || h <= 0.0f) {
            return;
        }
        if (active) {
            Skia.roundedRect(x, y, w, h, radius, argb);
            return;
        }
        if (matrices != null) {
            Render2DUtil.drawRoundedRect(matrices, x, y, w, h, radius, new Color(argb, true));
        }
    }

    /** 横向渐变圆角矩形（Skia 走真 shader，回退走原渐变） */
    public static void gradient(float x, float y, float w, float h, float radius, int left, int right) {
        if (w <= 0.0f || h <= 0.0f) {
            return;
        }
        if (active) {
            Skia.roundedRectGradient(x, y, w, h, radius, left, right);
            return;
        }
        if (matrices != null) {
            Render2DUtil.drawRoundedRectGradient(matrices, x, y, w, h, radius, new Color(left, true), new Color(right, true), 20);
        }
    }

    /** 局部坐标版的描边，见 {@link #chromeLocal} */
    public static void outlineLocal(float x, float y, float w, float h, float radius, float thickness, int argb) {
        if (w <= 0.0f || h <= 0.0f) {
            return;
        }
        if (!active) {
            if (matrices != null) {
                Render2DUtil.drawRoundedStroke(matrices, x, y, w, h, radius, new Color(argb, true), 16);
            }
            return;
        }
        try {
            org.joml.Matrix4f m = matrices.peek().getPositionMatrix();
            float tx = m.m30();
            float ty = m.m31();
            float sx = m.m00();
            float sy = m.m11();
            float s = Math.min(sx, sy);
            Skia.roundedRectOutline(tx + x * sx, ty + y * sy, w * sx, h * sy, radius * s, thickness * s, argb, argb);
        } catch (Throwable ignored) {
        }
    }

    public static void outline(float x, float y, float w, float h, float radius, float thickness, int argb) {
        if (w <= 0.0f || h <= 0.0f) {
            return;
        }
        if (active) {
            Skia.roundedRectOutline(x, y, w, h, radius, thickness, argb, argb);
            return;
        }
        if (matrices != null) {
            Render2DUtil.drawRoundedStroke(matrices, x, y, w, h, radius, new Color(argb, true), 20);
        }
    }

    /**
     * 投影（替代 {@code Render2DUtil.drawDropShadow}）。
     *
     * <p>Skia 下就是一笔真高斯；回退时调用原方法，观感保持。
     * 注意 Skia 的 blur 半径按 GUI 逻辑像素给，回退通路的实现会自己处理缩放。
     */
    public static void shadow(float x, float y, float w, float h, float radius) {
        if (w <= 0.0f || h <= 0.0f) {
            return;
        }
        if (active) {
            Skia.shadow(x, y + 2.0f, w, h, radius, SkiaTheme.shadowBlur, SkiaTheme.shadow);
            return;
        }
        if (matrices != null) {
            Render2DUtil.drawDropShadow(matrices, x, y, w, h, radius);
        }
    }

    /** 卡片：Skia 下会先铺一层真高斯阴影 */
    public static void card(float x, float y, float w, float h, float radius, int argb) {
        if (active && SkiaTheme.shadow != 0) {
            Skia.shadow(x, y + 3.0f, w, h, radius, SkiaTheme.shadowBlur, SkiaTheme.shadow);
        }
        chrome(x, y, w, h, radius, argb);
    }
}
