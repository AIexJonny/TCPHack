// F:/TCPHack/src/main/java/team/tcp/api/utils/skia/SkiaTheme.java
package team.tcp.api.utils.skia;

import team.tcp.mod.gui.PinkTheme;

/**
 * Skia 侧的唯一配色/尺寸来源（业主要求：代码集中，改观感只动一个地方）。
 *
 * <p>来源分两层：
 * <ol>
 *   <li>默认取 {@link PinkTheme} 的当前主题色（跟 ClickGui 主题联动）；</li>
 *   <li>界面自己有的配置（例如 ClickGui 的 {@code Radius/HoverColor/Alpha}）通过
 *       {@link #apply} 覆盖进来 —— 这样这个类不需要知道任何模块的内部结构，
 *       也不会因为某个设置改成 private 就编译不过。</li>
 * </ol>
 *
 * <p>配色/尺寸都是普通静态字段，绘制循环里直接读，不做任何分配。
 */
public final class SkiaTheme {

    /* ---------- 颜色（ARGB） ---------- */
    /** 页面底色（主菜单/HUD 面板后面那层） */
    public static int pageBg = 0xB0000000;
    /** 面板底 */
    public static int panelBg = 0xFF222C4E;
    /** 面板描边 */
    public static int panelBorder = 0x33FFFFFF;
    /** 主文字 */
    public static int textMain = 0xFFFFFFFF;
    /** 次要文字 */
    public static int textDim = 0x99FFFFFF;
    /** 强调色（选中/开启） */
    public static int accent = 0xFF7FB8E8;
    /** 次强调（数值/开关） */
    public static int accent2 = 0xFFF5C86B;
    /** 悬停底 */
    public static int hover = 0xFF344A7A;
    /** 关闭态行底 */
    public static int rowIdle = 0x32FFFFFF;
    /** 阴影色 */
    public static int shadow = 0x66000000;
    /** 是否玻璃/浅色主题（影响描边与文字对比策略） */
    public static boolean glass;

    /* ---------- 尺寸（GUI 逻辑像素） ---------- */
    public static float panelRadius = 12.0f;
    public static float rowRadius = 5.0f;
    public static float rowHeight = 13.0f;
    public static float panelPad = 6.0f;
    public static float itemGap = 2.0f;
    public static float titleSize = 11.0f;
    public static float textSize = 9.0f;
    public static float smallSize = 7.5f;
    /** 面板阴影模糊半径 */
    public static float shadowBlur = 10.0f;

    private SkiaTheme() {
    }

    /** 从当前主题色同步（放在每帧绘制前调一次，成本就是几次字段赋值）。 */
    public static void syncFromTheme() {
        try {
            panelBg = PinkTheme.PANEL_BG != null ? PinkTheme.PANEL_BG.getRGB() : panelBg;
            textMain = PinkTheme.TEXT_MAIN != null ? PinkTheme.TEXT_MAIN.getRGB() : textMain;
            panelBorder = PinkTheme.BORDER != null ? (0x40 << 24 | PinkTheme.BORDER.getRGB() & 0xFFFFFF) : panelBorder;
            shadow = PinkTheme.SHADOW != null ? (0x66 << 24 | PinkTheme.SHADOW.getRGB() & 0xFFFFFF) : shadow;
            glass = PinkTheme.liquidGlass;
        } catch (Throwable ignored) {
            // 主题还没初始化时保持上一次的值
        }
    }

    /**
     * 由界面覆盖自己的配置（ClickGui 的 Radius/HoverColor/Alpha 等）。
     *
     * @param panelBg     面板底，传 0 表示不改
     * @param hoverColor  悬停底，传 0 表示不改
     * @param accentColor 强调色，传 0 表示不改
     * @param radius      圆角，传 &lt;=0 表示不改
     * @param rowHeight   行高，传 &lt;=0 表示不改
     */
    public static void apply(int panelBg, int hoverColor, int accentColor, float radius, float rowHeight) {
        if (panelBg != 0) {
            SkiaTheme.panelBg = panelBg;
        }
        if (hoverColor != 0) {
            hover = hoverColor;
        }
        if (accentColor != 0) {
            accent = accentColor;
        }
        if (radius > 0.0f) {
            panelRadius = radius;
            rowRadius = Math.max(2.0f, radius * 0.4f);
        }
        if (rowHeight > 0.0f) {
            SkiaTheme.rowHeight = rowHeight;
        }
    }

    /** 行高的一半，供居中排版用 */
    public static float rowHalf() {
        return rowHeight * 0.5f;
    }
}
