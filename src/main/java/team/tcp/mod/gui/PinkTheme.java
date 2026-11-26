/*
 * 文件: F:\TCPHack\src\main\java\team\tcp\mod\gui\PinkTheme.java
 * 说明: ClickGUI/HUD 主题色统一入口，支持三套可切换主题（见 Mode）。
 * 可爱 ≠ 粉红，靠的是: 低饱和高明度 + 圆润形状 + 柔和描边 + 暖调文字 + 高光/投影质感。
 * 三套主题:
 *   CandyJelly 糖果果冻 —— 马卡龙低饱和 + 行顶高光 + 面板投影
 *   BlueMoon   蓝白 —— 立绘同款：藏青底 + 天蓝强调 + 金色点缀（深色主题）
 *   Glass      玻璃拟态 —— 半透明面板 + 白色半透明描边 + 投影
 * 色值随主题变化，故为可变静态字段；由 apply(Mode) 统一赋值。
 */
package team.tcp.mod.gui;

import java.awt.Color;

/**
 * 主题色常量（随主题可变），供 ClickGUI/HUD 各处统一引用。
 */
public final class PinkTheme {

    /** 主题模式，可在 ClickGUI 的「主题」项切换 */
    public enum Mode {
        /** 糖果果冻：马卡龙低饱和 + 高光 + 投影 */
        CandyJelly,
        /** 蓝白：立绘同款藏青/天蓝/金 */
        BlueMoon,
        /** 玻璃拟态：半透明 + 白色描边 */
        Glass,
        /**
         * 液态玻璃：参考 Monase 那种「一整块磨砂」——
         * 近单色、极低对比、大圆角、白色弱描边、强背景模糊，全靠质感而不是彩色强调。
         */
        LiquidGlass
    }

    /* —— 主题色（由 apply 赋值）—— */
    public static Color PAGE_BG;
    public static Color CARD_BG;
    public static Color ROW_IDLE;
    public static Color PANEL_BG;
    public static Color TEXT_MAIN;
    public static Color TEXT_SUB;
    public static Color BORDER;
    public static Color ACCENT;
    public static Color ACCENT_HOVER;
    public static Color ACCENT_LIGHT;
    public static Color HEADER;
    public static Color HEADER_TEXT;
    public static Color BLUE;
    public static Color BLUE_HOVER;
    public static Color BLUE_LIGHT;
    public static Color LILAC;
    public static Color LILAC_HOVER;
    public static Color MINT;
    public static Color LEMON;
    public static Color GLOSS;
    /** 标题栏渐变的第二色；为 null 时标题栏用单色 */
    public static Color HEADER_GRADIENT;
    public static Color HUD_BG;

    /* —— 语义别名：功能项=第一强调色，设置项=第二强调色 —— */
    public static Color MODULE_ACCENT;
    public static Color MODULE_ACCENT_HOVER;
    public static Color SETTING_ACCENT;
    public static Color SETTING_ACCENT_HOVER;
    public static Color SETTING_ACCENT_LIGHT;

    /* —— 渲染开关（随主题变化）—— */
    /** 行顶部高光条（果冻/玻璃质感） */
    public static boolean glossOn;
    /** 列面板柔和投影（浮起感） */
    public static boolean shadowOn;
    /** 面板白色半透明描边（玻璃质感，替代粉彩描边） */
    public static boolean glassBorder;
    /** 液态玻璃：透明度/模糊另有一套取值，渲染各处按这个开关走 */
    public static boolean liquidGlass;
    /**
     * 面板投影色。原来写死在 Render2DUtil 里是暖灰(70,55,65)，
     * 压在浅色玻璃上一眼就脏；液态玻璃要的是"冷、淡、几乎看不见"的一层。
     */
    public static Color SHADOW;

    /* —— 形状（随主题变：糖果更圆润、蓝白/玻璃更利落）—— */
    /** 圆角半径：行/按钮 */
    public static float RADIUS_ROW;
    /** 圆角半径：列面板/卡片 */
    public static float RADIUS_PANEL;

    static {
        apply(Mode.CandyJelly);
    }

    /** 应用主题：统一给全部色值与渲染开关赋值 */
    public static void apply(Mode mode) {
        Mode m = mode == null ? Mode.CandyJelly : mode;
        liquidGlass = m == Mode.LiquidGlass;
        switch (m) {
            case BlueMoon -> applyBlueMoon();
            case Glass -> applyGlass();
            case LiquidGlass -> applyLiquidGlass();
            default -> applyCandyJelly();
        }
        MODULE_ACCENT = ACCENT;
        MODULE_ACCENT_HOVER = ACCENT_HOVER;
        SETTING_ACCENT = BLUE;
        SETTING_ACCENT_HOVER = BLUE_HOVER;
        SETTING_ACCENT_LIGHT = BLUE_LIGHT;
    }

    /** B 糖果果冻：马卡龙低饱和 */
    private static void applyCandyJelly() {
        PAGE_BG = new Color(255, 248, 250);
        CARD_BG = new Color(255, 255, 255);
        // 别调太浅：与 PANEL_BG(255,240,245) 差值过小时，行胶囊两端的圆弧会糊进面板里看不见
        ROW_IDLE = new Color(255, 224, 233);
        PANEL_BG = new Color(255, 240, 245);
        TEXT_MAIN = new Color(107, 91, 98);
        TEXT_SUB = new Color(179, 162, 168);
        BORDER = new Color(255, 217, 226);
        ACCENT = new Color(255, 183, 197);
        ACCENT_HOVER = new Color(255, 159, 178);
        ACCENT_LIGHT = new Color(255, 217, 224);
        HEADER = new Color(255, 194, 209);
        HEADER_TEXT = new Color(255, 255, 255);
        BLUE = new Color(168, 218, 220);
        BLUE_HOVER = new Color(143, 207, 209);
        BLUE_LIGHT = new Color(228, 244, 244);
        LILAC = new Color(205, 180, 219);
        LILAC_HOVER = new Color(183, 159, 201);
        MINT = new Color(181, 234, 215);
        LEMON = new Color(255, 243, 176);
        GLOSS = new Color(255, 255, 255, 110);
        HEADER_GRADIENT = MINT;              // 糖果：标题栏 粉→薄荷 渐变
        HUD_BG = new Color(255, 240, 245);
        RADIUS_ROW = 5.5f;
        RADIUS_PANEL = 9.0f;
        glossOn = false;
        shadowOn = true;
        glassBorder = false;
        SHADOW = new Color(70, 55, 65);
    }

    /** A 蓝白：取自立绘 illustration.png（藏青/天蓝/白/金） */
    private static void applyBlueMoon() {
        PAGE_BG = new Color(27, 35, 64);
        CARD_BG = new Color(46, 58, 107);
        ROW_IDLE = new Color(46, 58, 107);
        PANEL_BG = new Color(34, 44, 78);
        TEXT_MAIN = new Color(255, 255, 255);
        TEXT_SUB = new Color(168, 190, 225);
        BORDER = new Color(127, 184, 232, 120);
        ACCENT = new Color(127, 184, 232);
        ACCENT_HOVER = new Color(159, 205, 240);
        ACCENT_LIGHT = new Color(52, 74, 122);
        HEADER = new Color(58, 84, 145);
        HEADER_TEXT = new Color(255, 255, 255);
        BLUE = new Color(245, 200, 107);
        BLUE_HOVER = new Color(255, 216, 140);
        BLUE_LIGHT = new Color(74, 62, 40);
        LILAC = new Color(168, 150, 220);
        LILAC_HOVER = new Color(196, 180, 240);
        MINT = new Color(140, 220, 200);
        LEMON = new Color(255, 243, 176);
        GLOSS = new Color(255, 255, 255, 40);
        HEADER_GRADIENT = null;              // 蓝白：标题栏单色，靠星光点缀
        HUD_BG = new Color(34, 44, 78);
        RADIUS_ROW = 3.5f;
        RADIUS_PANEL = 6.0f;
        glossOn = false;
        shadowOn = true;
        glassBorder = false;
        SHADOW = new Color(8, 10, 20);
    }

    /** C 玻璃拟态：半透明 + 白色描边 */
    private static void applyGlass() {
        PAGE_BG = new Color(235, 242, 250, 40);
        CARD_BG = new Color(255, 255, 255, 70);
        ROW_IDLE = new Color(255, 255, 255, 90);
        PANEL_BG = new Color(255, 255, 255, 60);
        TEXT_MAIN = new Color(58, 62, 78);
        TEXT_SUB = new Color(126, 132, 152);
        BORDER = new Color(255, 255, 255, 170);
        ACCENT = new Color(255, 150, 186);
        ACCENT_HOVER = new Color(255, 118, 166);
        ACCENT_LIGHT = new Color(255, 255, 255, 110);
        HEADER = new Color(255, 255, 255, 120);
        HEADER_TEXT = new Color(58, 62, 78);
        BLUE = new Color(126, 200, 227);
        BLUE_HOVER = new Color(96, 180, 214);
        BLUE_LIGHT = new Color(255, 255, 255, 110);
        LILAC = new Color(205, 180, 219);
        LILAC_HOVER = new Color(183, 159, 201);
        MINT = new Color(181, 234, 215);
        LEMON = new Color(255, 243, 176);
        GLOSS = new Color(255, 255, 255, 130);
        HEADER_GRADIENT = null;              // 玻璃：标题栏单色，靠描边+磨砂
        HUD_BG = new Color(240, 246, 252, 120);
        RADIUS_ROW = 4.0f;
        RADIUS_PANEL = 7.0f;
        glossOn = false;
        shadowOn = true;
        glassBorder = true;
        SHADOW = new Color(61, 74, 94);
    }

    /**
     * D 液态玻璃：照 Monase 的观感取值。
     *
     * <p>要点（和玻璃拟态 Glass 的区别）：
     * <ul>
     *   <li><b>近单色</b>：强调色是接近白的冷灰，不再有粉/蓝彩度，避免"彩色玻璃"那种廉价感；</li>
     *   <li><b>低对比</b>：面板只比背景亮一点点，靠背景强模糊带来的明暗变化撑层次；</li>
     *   <li><b>大圆角</b>：行 9px、面板 16px，接近参考图里的胶囊/大圆角；</li>
     *   <li><b>白色弱描边 + 极淡顶部高光</b>：玻璃的"边"和"厚度"就这两笔。</li>
     * </ul>
     */
    private static void applyLiquidGlass() {
        // —— 浅色玻璃（对齐参考图里那块浮在模糊天空上的乳白面板）——
        //
        // 关键不是"压暗"，而是"提亮"：参考图里天空是亮的、面板是半透明乳白，
        // 靠背景模糊 + 白色描边 + 极淡投影撑起"一块玻璃"的感觉。
        // 上一版做成深色压底是走反了方向（业主：像原来那套只换了个色）。
        PAGE_BG = new Color(255, 255, 255, 26);   // 极淡白洗：几乎不压暗，只把画面提亮一档
        CARD_BG = new Color(255, 255, 255, 170);
        // 未启用行完全不铺底：参考图里的列表就是"文字直接浮在玻璃上"
        ROW_IDLE = new Color(255, 255, 255, 0);
        PANEL_BG = new Color(255, 255, 255, 150);
        TEXT_MAIN = new Color(56, 60, 68);        // 乳白玻璃上用深灰字
        TEXT_SUB = new Color(126, 132, 142);
        BORDER = new Color(255, 255, 255, 140);   // 亮白描边 = 玻璃的高光边
        ACCENT = new Color(235, 240, 250);        // 启用胶囊：比面板更白的乳白
        ACCENT_HOVER = new Color(255, 255, 255);
        ACCENT_LIGHT = new Color(255, 255, 255, 120);
        HEADER = new Color(255, 255, 255, 190);
        HEADER_TEXT = new Color(38, 42, 50);      // 分类头/启用行文字（深色，压在乳白上说）
        BLUE = new Color(150, 180, 215);
        BLUE_HOVER = new Color(120, 160, 205);
        BLUE_LIGHT = new Color(255, 255, 255, 150);
        LILAC = new Color(190, 186, 215);
        LILAC_HOVER = new Color(170, 165, 200);
        MINT = new Color(175, 215, 200);
        LEMON = new Color(240, 232, 190);
        GLOSS = new Color(255, 255, 255, 0);      // 关掉逐行高光条：参考图里没有这些"贴条"
        HEADER_GRADIENT = null;
        HUD_BG = new Color(255, 255, 255, 150);
        RADIUS_ROW = 10.0f;
        RADIUS_PANEL = 18.0f;
        glossOn = false;                          // 同上：高光只留在描边与投影里
        shadowOn = true;
        glassBorder = true;
        SHADOW = new Color(120, 138, 165);        // 冷调、很淡的一层投影
    }

    private PinkTheme() {
    }
}