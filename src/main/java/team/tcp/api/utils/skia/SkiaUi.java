// F:/TCPHack/src/main/java/team/tcp/api/utils/skia/SkiaUi.java
package team.tcp.api.utils.skia;

/**
 * Skia 的 UI 通用件：面板 / 行 / 滑条 / 开关 / 色块 / 文本 / 分隔线 / 滚动裁剪。
 *
 * <p>设计原则（业主：代码集中、绘制逻辑要完美）：
 * <ul>
 *   <li><b>只在这里写 UI 画法</b>：各个 Screen 只调这些方法，不直接碰 Skija；
 *       将来换观感只改这一个文件 + {@link SkiaTheme}。</li>
 *   <li><b>一帧一次</b>：调用方在帧首 {@link SkiaContext#beginFrame()} + {@link SkiaContext#pushGlState()}，
 *       帧末 pop + endFrame；本类内部<b>不加</b>这些开销大的调用。</li>
 *   <li><b>零分配</b>：不做字符串拼接（数值由调用方格式化好传进来）。</li>
 *   <li><b>状态齐全</b>：每个控件都支持 idle / hover / active(开启) 三态，和设计规范对齐。</li>
 * </ul>
 *
 * <p>坐标系：与 {@link Skia} 一致 —— 传 GUI 逻辑像素 + 左上原点。
 */
public final class SkiaUi {

    private SkiaUi() {
    }

    /* ==================== 面板 ==================== */

    /** 面板：真高斯阴影 + 底 + 描边（一屏几十个面板也只各一笔） */
    public static void panel(float x, float y, float w, float h) {
        panel(x, y, w, h, SkiaTheme.panelRadius);
    }

    public static void panel(float x, float y, float w, float h, float radius) {
        if (w <= 0.0f || h <= 0.0f) {
            return;
        }
        Skia.shadow(x, y + 3.0f, w, h, radius, SkiaTheme.shadowBlur, SkiaTheme.shadow);
        Skia.roundedRect(x, y, w, h, radius, SkiaTheme.panelBg);
        Skia.roundedRectOutline(x, y, w, h, radius, 1.0f, SkiaTheme.panelBorder, SkiaTheme.panelBorder);
    }

    /** 顶栏（分类栏/标题栏）：强调色胶囊 */
    public static void header(float x, float y, float w, float h, String title, float titleSize) {
        Skia.roundedRect(x, y, w, h, Math.min(h * 0.5f, SkiaTheme.panelRadius), SkiaTheme.accent);
        if (title != null && !title.isEmpty()) {
            float tw = Skia.textWidth(title, titleSize, true);
            Skia.text(title, x + (w - tw) * 0.5f, Skia.baseline(y + h * 0.5f, titleSize, true), titleSize,
                    0xFF141A2E, true);
        }
    }

    /* ==================== 行（开关/按钮） ==================== */

    /**
     * 一行控件。
     *
     * @param state 0=idle 1=hover 2=active(开启/选中)
     */
    public static void row(float x, float y, float w, float h, int state, String label, float textSize, int valueColor, String value) {
        int bg = state == 2 ? blend(SkiaTheme.accent, 0.58f) : (state == 1 ? SkiaTheme.hover : SkiaTheme.rowIdle);
        Skia.roundedRect(x, y, w, h, SkiaTheme.rowRadius, bg);
        if (label != null && !label.isEmpty()) {
            Skia.text(label, x + 4.0f, y + h * 0.5f + textSize * 0.36f, textSize,
                    state == 2 ? SkiaTheme.textMain : SkiaTheme.textDim, state == 2);
        }
        if (value != null && !value.isEmpty()) {
            float vw = Skia.textWidth(value, textSize, true);
            Skia.text(value, x + w - vw - 4.0f, Skia.baseline(y + h * 0.5f, textSize, true), textSize,
                    valueColor != 0 ? valueColor : SkiaTheme.textMain, true);
        }
    }

    /** 开关：右侧小胶囊 + 圆点 */
    public static void toggle(float x, float y, float w, float h, boolean on) {
        float th = h * 0.5f;
        float tw = th * 1.9f;
        float tx = x + w - tw - 4.0f;
        float ty = y + (h - th) * 0.5f;
        Skia.roundedRect(tx, ty, tw, th, th * 0.5f, on ? SkiaTheme.accent : 0x40FFFFFF);
        float knob = th * 0.78f;
        float kx = on ? (tx + tw - knob - (th - knob) * 0.5f) : (tx + (th - knob) * 0.5f);
        Skia.circle(kx + knob * 0.5f, ty + th * 0.5f, knob * 0.5f, on ? 0xFFFFFFFF : 0xFFBFC6D8);
    }

    /* ==================== 滑条 / 数值 ==================== */

    /** 滑条：底轨 + 已填充 + 圆头 + 右侧数值 */
    public static void slider(float x, float y, float w, float h, float t, String label, float textSize, String value) {
        Skia.roundedRect(x, y, w, h, SkiaTheme.rowRadius, SkiaTheme.rowIdle);
        if (label != null && !label.isEmpty()) {
            Skia.text(label, x + 4.0f, y + h * 0.5f + textSize * 0.36f, textSize, SkiaTheme.textDim, false);
        }
        float trackW = w * 0.42f;
        float trackX = x + w - trackW - 16.0f;
        float trackY = y + h * 0.5f - 1.1f;
        float clamp = Math.max(0.0f, Math.min(1.0f, t));
        Skia.roundedRect(trackX, trackY, trackW, 2.2f, 1.1f, 0x46FFFFFF);
        Skia.roundedRect(trackX, trackY, trackW * clamp, 2.2f, 1.1f, SkiaTheme.accent);
        Skia.circle(trackX + trackW * clamp, trackY + 1.1f, 1.6f, 0xFFFFFFFF);
        if (value != null && !value.isEmpty()) {
            float vw = Skia.textWidth(value, textSize, true);
            Skia.text(value, x + w - vw - 4.0f, Skia.baseline(y + h * 0.5f, textSize, true), textSize, SkiaTheme.textMain, true);
        }
    }

    /* ==================== 色块 / 分隔线 ==================== */

    public static void colorSwatch(float x, float y, float size, int argb) {
        Skia.roundedRect(x, y, size, size, size * 0.25f, argb);
        Skia.roundedRectOutline(x, y, size, size, size * 0.25f, 1.0f, 0x66FFFFFF, 0x66FFFFFF);
    }

    /** 分隔线（面板内部） */
    public static void separator(float x, float y, float w) {
        Skia.rect(x, y, w, 1.0f, 0x33FFFFFF);
    }

    /* ==================== 滚动 / 裁剪 ==================== */

    /** 开始一个滚动区域：调用方随后正常按 GUI 坐标画，超出部分会被裁掉 */
    public static void beginScroll(float x, float y, float w, float h, float radius) {
        Skia.save();
        Skia.clip(x, y, w, h, radius);
    }

    public static void endScroll() {
        Skia.restore();
    }

    /* ==================== 文本 ==================== */

    public static void title(String text, float x, float y, float size) {
        Skia.text(text, x, y, size, SkiaTheme.textMain, true);
    }

    public static void label(String text, float x, float y, float size) {
        Skia.text(text, x, y, size, SkiaTheme.textDim, false);
    }

    public static void value(String text, float x, float y, float size, int color) {
        Skia.text(text, x, y, size, color != 0 ? color : SkiaTheme.textMain, true);
    }

    /** 居中文本：返回画完后的右边界，便于继续排版 */
    public static float centerText(String text, float cx, float baseline, float size, int color, boolean bold) {
        float w = Skia.textWidth(text, size, bold);
        Skia.text(text, cx - w * 0.5f, baseline, size, color, bold);
        return cx + w * 0.5f;
    }

    /* ==================== 内部 ==================== */

    /** 以 alpha 比例把颜色压暗/提亮（用于开启态底） */
    private static int blend(int argb, float alpha) {
        int a = (int) (((argb >>> 24) & 0xFF) * alpha);
        return a << 24 | argb & 0xFFFFFF;
    }
}
