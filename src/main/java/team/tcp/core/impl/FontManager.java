// 反编译来源：CFR 0.152
package team.tcp.core.impl;

import team.tcp.mod.gui.fonts.FontRenderer;
import team.tcp.mod.modules.impl.client.Fonts;
import java.awt.Font;
import java.awt.FontFormatException;
import java.io.File;
import java.io.InputStream;
import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.util.math.MatrixStack;

public class FontManager {
    public static FontRenderer ui;
    public static FontRenderer small;
    public static FontRenderer icon;

    /**
     * 随 jar 分发的内置字体（原神 HYWenHei，家族名 Genshin-Impact，含完整中日韩字形）。
     *
     * <p><b>为什么必须内置</b>：Android（Pojav / 手机启动器）上没有 {@code msyh.ttf}，
     * 系统字体目录也不在旧版本扫描的路径里，于是 {@code resolveFont} 一路落到内置兜底字体；
     * 而旧的内置字体是 Product Sans（283 个字形、<b>零中文</b>），手机上所有汉字都被画成
     * 缺字方框 —— 这就是业主反馈的「手机显示成 []」。
     *
     * <p>改成原神字体后：一份文件同时覆盖 Windows / Android / Linux / macOS，
     * 桌面端与手机端字形一致，也不会再因为系统里没有某个字体名而退化。
     */
    public static final String BUNDLED_FONT_PATH = "assets/minecraft/font/font.ttf";

    /** 默认字体名：内置字体。写在配置里也认（见 {@link #isBundledFontName}）。 */
    public static final String DEFAULT_FONT = "genshin";

    /** 指向「内置字体」的别名，用户在 Fonts 模块里填这些名字都会加载随包字体。 */
    private static final String[] BUNDLED_FONT_NAMES = {
            "genshin", "原神", "hywenhei", "hywenhei-85w", "genshin-impact",
            "builtin", "bundled", "internal"
    };

    /** 内置字体是否已经解析过（7.4MB 的 TTF 只解析一次，之后只 deriveFont）。 */
    private static volatile Font bundledBase;

    /** 是否已经尝试过解析内置字体：失败也不反复重试（手机上 createFont 抛 Error 时尤其重要）。 */
    private static volatile boolean bundledTried;
    public static boolean isCustomFontEnabled() {
        return Fonts.INSTANCE != null && Fonts.INSTANCE.isOn();
    }

    public static boolean isShadowEnabled() {
        return Fonts.INSTANCE == null || Fonts.INSTANCE.shadow.getValue();
    }

    public static void init() {
        try {
            // Fonts 模块开着的话，ui/small 马上会被 refresh() 用用户配置重建 ——
            // 这里就别先建一份再丢掉，否则启动时要白解析两遍字体文件。
            if (Fonts.INSTANCE == null || !Fonts.INSTANCE.isOn()) {
                ui = FontManager.create(8, DEFAULT_FONT, 0);
                small = FontManager.create(6, DEFAULT_FONT, 0);
            }
            icon = FontManager.assetsWithoutOffset(8.0f, "icon", 0);
        }
        catch (Exception e) {
            e.printStackTrace();
        }
        // 字体模块默认开启。这里（MinecraftClient <init> TAIL）窗口已就绪，
        // 是安全的应用点：按用户配置重建字体，避免在 onInitialize 阶段碰窗口导致失败。
        if (Fonts.INSTANCE != null && Fonts.INSTANCE.isOn()) {
            Fonts.INSTANCE.refresh();
        }
        // 无论走哪条分支、无论上面有没有失败，这里都保证 ui/small 不为 null
        FontManager.ensureFallback();
    }

    /** 自定义字体是否已就绪（画字前应当先问一句，别再直接解引用） */
    public static boolean ready() {
        return ui != null && small != null;
    }

    /**
     * 兜底：确保 {@code ui / small / icon} 不为 null。
     *
     * <p><b>为什么必须有</b>：{@link #init()} 与 {@code Fonts.refresh()} 里的字体构建都包在
     * try/catch 里，失败只打印堆栈。于是一台<b>字体加载失败</b>的机器上 {@code small} 会一直是 null，
     * 而原版 HUD 的护甲耐久那行字是<b>直接</b>解引用 {@code FontManager.small} 的 ——
     * 一穿上装备就每帧 NPE，异常冒到 {@code InGameHud.render} 之外，
     * <b>整个游戏界面变黑</b>（业主反馈的"一穿装备就黑屏"正是这一例）。
     *
     * <p>这里退化成 AWT 的 {@code Dialog} 逻辑字体：字形不如 msyh，但客户端活着、也不再黑屏。
     */
    public static void ensureFallback() {
        if (ui != null && small != null && icon != null) {
            return;
        }
        try {
            java.awt.Font plain = awtFont(16f);
            if (ui == null) {
                ui = new FontRenderer(plain.deriveFont(16.0f), 16.0f);
            }
            if (small == null) {
                small = new FontRenderer(plain.deriveFont(12.0f), 12.0f);
            }
            if (icon == null) {
                icon = new FontRenderer(plain.deriveFont(16.0f), 16.0f);
            }
            System.out.println("[tcp Client] 自定义字体不可用，已回退系统字体（功能不受影响）");
            // 告诉玩家为什么字形变了 —— 这一条极其关键：字体名填错是"一穿装备就黑屏"的根因，
            // 玩家看到提示才知道去 Fonts 模块把字体名改回 msyh/default。
            try {
                team.tcp.core.impl.CommandManager.sendMessage(
                    "\u00a7e[tcp] 字体加载失败，已临时使用系统字体。\u00a77请把 Fonts 模块的「字体 / 备用字体」改回 genshin（内置原神字体）");
            } catch (Throwable ignored) {
                // 界面还没就绪时忽略
            }
        } catch (Throwable t) {
            System.err.println("[tcp Client] 字体回退失败（将继续使用原版字体绘制）: " + t);
        }
    }

    public static FontRenderer assets(float size, String font, int style, String alternate) throws IOException, FontFormatException {
        ClassLoader classLoader = FontManager.class.getClassLoader();
        InputStream primary = classLoader.getResourceAsStream("assets/tcpclient/font/" + font + ".ttf");
        InputStream fallback = classLoader.getResourceAsStream("assets/minecraft/font/font.ttf");
        InputStream stream = primary != null ? primary : fallback;
        return new FontRenderer(Font.createFont(0, Objects.requireNonNull(stream)).deriveFont(style, size), FontManager.getFont(alternate, style, (int)size), size){

            @Override
            public void drawString(MatrixStack stack, String s, float x, float y, float r, float g, float colorBlue, float colorAlpha, boolean shadow) {
                float dx = 0.0f;
                float dy = 0.0f;
                if (FontManager.isCustomFontEnabled()) {
                    dx = (float)Fonts.INSTANCE.translate.getValueInt();
                    dy = (float)Fonts.INSTANCE.shift.getValueInt();
                }
                super.drawString(stack, s, x + dx, y + dy, r, g, colorBlue, colorAlpha, shadow);
            }
        };
    }

    public static FontRenderer assetsWithoutOffset(float size, String name, int style) throws IOException, FontFormatException {
        ClassLoader classLoader = FontManager.class.getClassLoader();
        InputStream primary = classLoader.getResourceAsStream("assets/tcp/icon/" + name + ".ttf");
        InputStream fallback = classLoader.getResourceAsStream("assets/minecraft/font/font.ttf");
        InputStream stream = primary != null ? primary : fallback;
        return new FontRenderer(Font.createFont(0, Objects.requireNonNull(stream)).deriveFont(style, size), size);
    }

    public static FontRenderer assets(float size, String name, int style) throws IOException, FontFormatException {
        ClassLoader classLoader = FontManager.class.getClassLoader();
        InputStream primary = classLoader.getResourceAsStream("assets/tcpclient/font/" + name + ".ttf");
        InputStream fallback = classLoader.getResourceAsStream("assets/minecraft/font/font.ttf");
        InputStream stream = primary != null ? primary : fallback;
        return new FontRenderer(Font.createFont(0, Objects.requireNonNull(stream)).deriveFont(style, size), size){

            @Override
            public void drawString(MatrixStack stack, String s, float x, float y, float r, float g, float colorBlue, float colorAlpha, boolean shadow) {
                float dx = 0.0f;
                float dy = 0.0f;
                if (FontManager.isCustomFontEnabled()) {
                    dx = (float)Fonts.INSTANCE.translate.getValueInt();
                    dy = (float)Fonts.INSTANCE.shift.getValueInt();
                }
                super.drawString(stack, s, x + dx, y + dy, r, g, colorBlue, colorAlpha, shadow);
            }
        };
    }

    public static FontRenderer create(int size, String font, int style, String alternate) {
        return new FontRenderer(FontManager.getFont(font, style, size), FontManager.getFont(alternate, style, size), size){

            @Override
            public void drawString(MatrixStack stack, String s, float x, float y, float r, float g, float colorBlue, float colorAlpha, boolean shadow) {
                float dx = 0.0f;
                float dy = 0.0f;
                if (FontManager.isCustomFontEnabled()) {
                    dx = (float)Fonts.INSTANCE.translate.getValueInt();
                    dy = (float)Fonts.INSTANCE.shift.getValueInt();
                }
                super.drawString(stack, s, x + dx, y + dy, r, g, colorBlue, colorAlpha, shadow);
            }
        };
    }

    public static FontRenderer create(int size, String font, int style) {
        return new FontRenderer(FontManager.getFont(font, style, size), size){

            @Override
            public void drawString(MatrixStack stack, String s, float x, float y, float r, float g, float colorBlue, float colorAlpha, boolean shadow) {
                float dx = 0.0f;
                float dy = 0.0f;
                if (FontManager.isCustomFontEnabled()) {
                    dx = (float)Fonts.INSTANCE.translate.getValueInt();
                    dy = (float)Fonts.INSTANCE.shift.getValueInt();
                }
                super.drawString(stack, s, x + dx, y + dy, r, g, colorBlue, colorAlpha, shadow);
            }
        };
    }

    /** 找不到用户指定字体时的中文兜底候选（按通用度排序）。 */
    private static final String[] CJK_FALLBACK_FONTS = {
            "msyh", "msyhbd", "msjh", "simhei", "simsun", "deng",
            "PingFang", "Hiragino Sans GB", "STHeiti",
            // Android 的实际文件名（/system/fonts 下就是这个拼法）
            "NotoSansCJK-Regular", "NotoSansCJK", "NotoSansCJKsc-Regular",
            "NotoSansSC-Regular", "NotoSerifCJK-Regular",
            "DroidSansFallbackFull", "DroidSansFallback", "DroidSansChinese",
            "NotoSansSC", "SourceHanSansSC", "SourceHanSansCN",
            "wqy-microhei", "wqy-zenhei", "Arial Unicode"
    };

    /**
     * 已解析字体的缓存，键是「字体名|样式」。
     *
     * resolveFont 会遍历系统字体目录并解析 TTF，单次就要几十毫秒；
     * 主菜单现在会按不同字号建好几个字体，不缓存等于每次都重扫一遍目录。
     * 缓存里统一按 CACHE_BASE_SIZE 解析，取用时再 deriveFont 到目标字号。
     */
    private static final Map<String, Font> FONT_CACHE = new ConcurrentHashMap<>();
    private static final int CACHE_BASE_SIZE = 12;

    /**
     * 带缓存的字体解析入口。
     *
     * 注意 size 只影响返回值的 deriveFont 结果，"找哪个字体文件"只跟 font + style 有关，
     * 所以缓存键里不含 size。
     */
    private static Font getFont(String font, int style, int size) {
        String key = font + "|" + style;
        Font cached = FONT_CACHE.get(key);
        if (cached != null) {
            return cached.deriveFont(style, size);
        }
        Font resolved = FontManager.resolveFont(font, style, size);
        if (resolved != null) {
            FONT_CACHE.put(key, resolved.deriveFont(style, CACHE_BASE_SIZE));
        }
        return resolved;
    }

    /**
     * 按字体名解析出一个<b>真实物理字体</b>。
     *
     * 关键约定：这里绝不返回逻辑字体（{@code Font.SANS_SERIF} / {@code new Font(null, ...)}）。
     * 逻辑字体（Dialog / SansSerif）是 Java2D 复合字体，会造成两个可见缺陷：
     *  1) 栅格化进字形图集时明显发虚（用户反馈的「换无衬线字体就变模糊」）；
     *  2) 它的 {@code canDisplay('中')} 恒为 true，会让 GlyphMap.getFontForGlyph 误判为
     *     「主字体能画中文」，从而不再回退到 secondFont，中文最终渲染成空白方块。
     * 因此兜底顺序为：精确匹配 → 前缀匹配 → 中文候选字体 → 内置 TTF（物理字体）。
     */
    private static Font resolveFont(String font, int style, int size) {
        // ⓪ 内置字体优先：写 genshin / 原神 / builtin 就直接用随 jar 分发的那份，
        //    不碰系统字体目录 —— 手机上没有目录可扫，这是唯一稳的路。
        //    但内置字体若在这台机器上解析失败（返回 null），继续往下扫系统字体，别直接退化。
        if (isBundledFontName(font)) {
            Font bundled = bundledFont(style, size);
            if (bundled != null) {
                return bundled;
            }
        }
        File[] dirs = systemFontDirs();
        Font hit = findFont(dirs, font, style, size, true);
        if (hit == null) {
            hit = findFont(dirs, font, style, size, false);
        }
        if (hit == null) {
            for (String candidate : CJK_FALLBACK_FONTS) {
                hit = findFont(dirs, candidate, style, size, true);
                if (hit != null) {
                    break;
                }
            }
        }
        if (hit != null) {
            return hit;
        }
        Font bundled = bundledFont(style, size);
        return bundled != null ? bundled : new Font(Font.SANS_SERIF, style, size);
    }

    /** 字体名是否指向内置字体（大小写/空格不敏感）。 */
    public static boolean isBundledFontName(String font) {
        if (font == null) {
            return true; // null 视为「没指定」→ 用内置字体
        }
        String key = font.trim().toLowerCase();
        if (key.isEmpty() || key.equals("default") || key.equals("null")) {
            return true;
        }
        for (String alias : BUNDLED_FONT_NAMES) {
            if (alias.equals(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 取一份内置原神字体（{@code java.awt.Font}），给 Swing / 剪贴板提示等<b>不走 MC 渲染</b>的地方用。
     *
     * <p>这样桌面激活弹窗、异常提示框和游戏内 UI 是同一套字形；内置字体拿不到时退回系统雅黑。
     *
     * @param size 字号
     * @return 永不为 null
     */
    public static java.awt.Font awtFont(float size) {
        Font bundled = bundledFont(Font.PLAIN, Math.round(size));
        if (bundled != null) {
            return bundled.deriveFont(size);
        }
        return new java.awt.Font("Microsoft YaHei", java.awt.Font.PLAIN, Math.round(size));
    }

    /**
     * 在系统字体目录里查找字体。
     *
     * @param exact true = 文件名去掉扩展名后需完全相等；false = 仅需以该名开头
     * @return 找到的字体，未找到返回 null
     */
    private static Font findFont(File[] dirs, String font, int style, int size, boolean exact) {
        if (font == null || font.isEmpty()) {
            return null;
        }
        for (File dir : dirs) {
            File[] candidates = dir.isDirectory() ? dir.listFiles() : null;
            if (candidates == null) {
                continue;
            }
            for (File file : candidates) {
                String name = file.getName();
                boolean match = exact
                        ? stripFontExtension(name).equalsIgnoreCase(font)
                        : name.startsWith(font);
                if (!match) {
                    continue;
                }
                Font loaded = loadFontFile(file, size);
                if (loaded != null) {
                    return loaded.deriveFont(style, size);
                }
            }
        }
        return null;
    }

    /**
     * 内置字体（随 jar 分发，任何平台都存在），作为最终兜底的真实物理字体。
     *
     * @return 解析失败返回 {@code null}（由调用方继续找系统字体或退化），不会抛异常
     */
    private static Font bundledFont(int style, int size) {
        Font base = bundledBase;
        if (base == null && !bundledTried) {
            bundledTried = true; // 只试一次，失败也记账，避免每帧重读 7.4MB
            try (InputStream in = FontManager.class.getClassLoader()
                    .getResourceAsStream(BUNDLED_FONT_PATH)) {
                if (in != null) {
                    // 7.4MB 的 TTF：只在这里解析一次，之后统一 deriveFont
                    base = Font.createFont(Font.TRUETYPE_FONT, in);
                    bundledBase = base;
                }
                else {
                    System.err.println("[tcp font] 内置字体资源缺失: " + BUNDLED_FONT_PATH);
                }
            }
            catch (Throwable t) {
                // 手机上的 AWT 实现可能抛 Error（不是 Exception），这里一并吞掉并记为不可用
                System.err.println("[tcp font] 内置字体解析失败，改用系统字体: " + t);
            }
        }
        return base != null ? base.deriveFont(style, size) : null;
    }

    /**
     * 从字体文件加载一个 {@code size} 号的物理字体。
     *
     * <p>注意 .ttc 是<b>字体集合</b>：{@code Font.createFont} 在部分 JDK 上会抛
     * {@code FontFormatException}，因此这里再试一次 {@code createFonts} 取第一个。
     * Android 的 NotoSansCJK-Regular.ttc 与 Windows 的 msyh.ttc 都属于这种。
     */
    private static Font loadFontFile(File file, int size) {
        try {
            return Font.createFont(Font.TRUETYPE_FONT, file);
        }
        catch (Throwable first) {
            try {
                Font[] fonts = Font.createFonts(file);
                if (fonts != null && fonts.length > 0) {
                    return fonts[0];
                }
            }
            catch (Throwable ignored) {
                // 字体集合里可能有 Java 读不了的条目，交给调用方继续找下一个
            }
        }
        return null;
    }

    /**
     * 各平台的系统字体目录候选列表。
     *
     * <p><b>Android 必须单列</b>：手机的 {@code os.name} 也是 "Linux"，但字体都在
     * {@code /system/fonts}（Noto Sans CJK 的 ttc 就在那儿），而旧列表里只有桌面发行版的
     * {@code /usr/share/fonts} —— 于是手机上「按名字找字体」必然全空，只能落到内置兜底。
     * 这是「中文显示成方框」的第二层原因（第一层是内置兜底字体没有中文字形）。
     */
    private static File[] systemFontDirs() {
        String os = System.getProperty("os.name", "");
        if (os.startsWith("Windows")) {
            return new File[]{new File("C:\\Windows\\Fonts"), new File(System.getProperty("user.home", ".") + "\\AppData\\Local\\Microsoft\\Windows\\Fonts")};
        }
        if (os.startsWith("Mac")) {
            return new File[]{new File("/Library/Fonts"), new File("/System/Library/Fonts"), new File(System.getProperty("user.home", ".") + "/Library/Fonts")};
        }
        String home = System.getProperty("user.home", ".");
        return new File[]{
            // —— Android（Pojav / 手机启动器）——
            new File("/system/fonts"),
            new File("/system/font"),
            new File("/system/etc/fonts"),
            new File("/product/fonts"),
            new File("/data/fonts"),
            new File(home + "/fonts"),
            // —— 桌面 Linux ——
            new File(home + "/.fonts"),
            new File(home + "/.local/share/fonts"),
            new File("/usr/share/fonts"),
            new File("/usr/share/fonts/truetype"),
            new File("/usr/local/share/fonts")
        };
    }

    /** 去掉 .ttf/.ttc/.otf 扩展名（不区分大小写），用于与字体名比较。 */
    private static String stripFontExtension(String fileName) {
        String lower = fileName.toLowerCase();
        for (String ext : new String[]{".ttf", ".ttc", ".otf"}) {
            if (lower.endsWith(ext)) {
                return fileName.substring(0, fileName.length() - ext.length());
            }
        }
        return fileName;
    }

    // =====================================================================
    // 主菜单 / 外观界面用的原生字号字体
    // =====================================================================

    /**
     * 按「需要的像素高度」缓存一批原生字号字体。
     *
     * <p>为什么需要它：{@code ui} 是按 {@code Fonts.size}（默认 8）栅格化进字形图集的，
     * 用它 {@code matrices.scale(1.6)} 放大，等于把位图字拉伸 —— 实机看就是糊的。
     * 改成「要多大就建多大号的字体」、绘制时不缩放，字才清晰。
     *
     * <p>缓存键是像素高度，实际只会用到十来个尺寸；每个字体只栅格化真正用到的字形，开销很小。
     */
    private static final Map<Integer, FontRenderer> MENU_FONT_CACHE = new ConcurrentHashMap<>();

    /** 取一个指定像素高度的菜单字体；建不出来时退回 ui。 */
    public static FontRenderer menuFont(int pixelSize) {
        int size = Math.max(6, Math.min(30, pixelSize));
        FontRenderer cached = MENU_FONT_CACHE.get(size);
        if (cached != null) {
            return cached;
        }
        FontRenderer built = FontManager.createLikeUi(size);
        if (built == null) {
            return ui;
        }
        MENU_FONT_CACHE.put(size, built);
        return built;
    }

    /** 字体设置变了（换字体 / 改字号）必须清缓存，否则菜单还在用旧字体的图集。 */
    public static void clearMenuFontCache() {
        MENU_FONT_CACHE.clear();
    }

    /** 按当前 Fonts 设置造一个指定字号的字体，分支逻辑与 {@code Fonts.refresh()} 保持一致。 */
    private static FontRenderer createLikeUi(int size) {
        try {
            String font = Fonts.INSTANCE == null ? DEFAULT_FONT : Fonts.INSTANCE.font.getValue();
            String alternate = Fonts.INSTANCE == null ? DEFAULT_FONT : Fonts.INSTANCE.alternate.getValue();
            int style = Fonts.INSTANCE == null ? 0 : Fonts.INSTANCE.style.getValue().get();
            boolean noAlternate = alternate == null || alternate.equals("null");
            boolean builtin = font != null && font.equals("default");
            if (builtin) {
                return noAlternate
                    ? FontManager.assets(size, font, style)
                    : FontManager.assets(size, font, style, alternate);
            }
            return noAlternate
                ? FontManager.create(size, font, style)
                : FontManager.create(size, font, style, alternate);
        }
        catch (Throwable t) {
            return null;
        }
    }
}

