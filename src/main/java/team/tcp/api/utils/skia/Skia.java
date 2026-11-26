// F:/TCPHack/src/main/java/team/tcp/api/utils/skia/Skia.java
package team.tcp.api.utils.skia;

import io.github.humbleui.skija.Canvas;
import io.github.humbleui.skija.ClipMode;
import io.github.humbleui.skija.Data;
import io.github.humbleui.skija.FilterTileMode;
import io.github.humbleui.skija.Font;
import io.github.humbleui.skija.FontMgr;
import io.github.humbleui.skija.FontStyle;
import io.github.humbleui.skija.ImageFilter;
import io.github.humbleui.skija.Paint;
import io.github.humbleui.skija.PaintMode;
import io.github.humbleui.skija.SamplingMode;
import io.github.humbleui.skija.Shader;
import io.github.humbleui.skija.Typeface;
import io.github.humbleui.types.RRect;
import io.github.humbleui.types.Rect;

import java.util.HashMap;
import java.util.Map;

/**
 * Skia 绘制助手：所有圆角/描边/阴影/文字都从这里出去。
 *
 * <h3>坐标系（踩过的坑，务必先读）</h3>
 * 布局全部用 <b>GUI 逻辑像素 + 左上角原点、y 向下</b>，这里收到的数值直接就是屏幕上
 * 看到的位置，<b>内部不再做任何 y 翻转</b>。
 *
 * <p>历史教训（2026-10-23 实测）：早先这里每个画法都按 {@code sy = guiHeight - y - height}
 * 翻了一次，理由是"Skija 画布是左下角原点"。实际 {@code Surface.wrapBackendRenderTarget}
 * 包主 FBO 之后画布<b>本来就是左上原点</b>，于是多翻了一次 → 所有 Skia 画的面板/文字都镜像到
 * 屏幕下半部分（HUD 编辑器画的框是 DrawContext 正向，和 Skia 内容永远上下对称分离）。
 * 标定验证：同一个 8×8 方块，DrawContext 画在 y=120 显示在 y=120，Skia 画在 y=120 却显示在
 * y=377（=505-120-8）。现在两边都走"给什么坐标就画在哪"，不再有偏差。
 *
 * <p>每个方法开头都判 {@link SkiaContext#canvas()} 是否为 null：原生库失败就静默跳过，
 * 这一条是"不崩、不花屏"的关键，别去掉。
 */
public final class Skia {

    private static FontMgr fontMgr;
    private static final Map<String, Font> FONTS = new HashMap<>();

    private Skia() {
    }

    public static boolean ready() {
        return SkiaContext.isAvailable() && SkiaContext.canvas() != null;
    }

    /* ==================== 基础几何 ==================== */

    public static void rect(float x, float y, float w, float h, int argb) {
        Canvas canvas = SkiaContext.canvas();
        if (canvas == null || w <= 0.0f || h <= 0.0f) {
            return;
        }
        float sy = y; // 画布原点已在左上、y 向下（和 MC 的 GUI 坐标一致），这里直接用
        try (Paint paint = fill(argb)) {
            canvas.drawRect(Rect.makeLTRB(x, sy, x + w, sy + h), paint);
        } catch (Throwable ignored) {
        }
    }

    public static void roundedRect(float x, float y, float w, float h, float radius, int argb) {
        Canvas canvas = SkiaContext.canvas();
        if (canvas == null || w <= 0.0f || h <= 0.0f) {
            return;
        }
        float sy = y; // 画布原点已在左上、y 向下（和 MC 的 GUI 坐标一致），这里直接用
        try (Paint paint = fill(argb)) {
            canvas.drawRRect(rrect(x, sy, w, h, radius), paint);
        } catch (Throwable ignored) {
        }
    }

    /** 横向渐变圆角矩形（左→右） */
    public static void roundedRectGradient(float x, float y, float w, float h, float radius, int left, int right) {
        Canvas canvas = SkiaContext.canvas();
        if (canvas == null || w <= 0.0f || h <= 0.0f) {
            return;
        }
        float sy = y; // 画布原点已在左上、y 向下（和 MC 的 GUI 坐标一致），这里直接用
        try (Paint paint = fill(0xFFFFFFFF);
             Shader shader = Shader.makeLinearGradient(x, sy, x + w, sy, new int[]{left, right})) {
            paint.setShader(shader);
            canvas.drawRRect(rrect(x, sy, w, h, radius), paint);
        } catch (Throwable ignored) {
        }
    }

    /** 135° 对角渐变圆角矩形（左上 → 右下） */
    public static void roundedRectDiagonal(float x, float y, float w, float h, float radius, int start, int end) {
        Canvas canvas = SkiaContext.canvas();
        if (canvas == null || w <= 0.0f || h <= 0.0f) {
            return;
        }
        float sy = y; // 画布原点已在左上、y 向下（和 MC 的 GUI 坐标一致），这里直接用
        try (Paint paint = fill(0xFFFFFFFF);
             Shader shader = Shader.makeLinearGradient(x, sy + h, x + w, sy, new int[]{start, end})) {
            paint.setShader(shader);
            canvas.drawRRect(rrect(x, sy, w, h, radius), paint);
        } catch (Throwable ignored) {
        }
    }

    /** 描边（真 stroke）：135° 渐变，左上亮 → 右下暗 */
    public static void roundedRectOutline(float x, float y, float w, float h, float radius, float thickness, int start, int end) {
        Canvas canvas = SkiaContext.canvas();
        if (canvas == null || w <= 0.0f || h <= 0.0f) {
            return;
        }
        float sy = y; // 画布原点已在左上、y 向下（和 MC 的 GUI 坐标一致），这里直接用
        try (Paint paint = fill(0xFFFFFFFF);
             Shader shader = Shader.makeLinearGradient(x, sy + h, x + w, sy, new int[]{start, end})) {
            paint.setShader(shader);
            paint.setMode(PaintMode.STROKE);
            paint.setStrokeWidth(thickness);
            // 向内描边：stroke 以路径为中心往外糊一半，直接按原矩形画会把线糊到面板外面
            // （灵动岛截图里"底边多一条戳出来的横线"就是这么来的）
            canvas.drawRRect(rrect(x + thickness * 0.5f, sy + thickness * 0.5f,
                    Math.max(0.0f, w - thickness), Math.max(0.0f, h - thickness),
                    Math.max(0.0f, radius - thickness * 0.5f)), paint);
        } catch (Throwable ignored) {
        }
    }

    /** 真高斯阴影 */
    public static void shadow(float x, float y, float w, float h, float radius, float blur, int argb) {
        Canvas canvas = SkiaContext.canvas();
        if (canvas == null || w <= 0.0f || h <= 0.0f) {
            return;
        }
        float sy = y; // 画布原点已在左上、y 向下（和 MC 的 GUI 坐标一致），这里直接用
        try (Paint paint = fill(argb);
             ImageFilter filter = ImageFilter.makeBlur(blur, blur, FilterTileMode.DECAL)) {
            paint.setImageFilter(filter);
            canvas.drawRRect(rrect(x, sy, w, h, radius), paint);
        } catch (Throwable ignored) {
        }
    }

    public static void circle(float cx, float cy, float r, int argb) {
        Canvas canvas = SkiaContext.canvas();
        if (canvas == null || r <= 0.0f) {
            return;
        }
        try (Paint paint = fill(argb)) {
            canvas.drawCircle(cx, cy, r, paint);
        } catch (Throwable ignored) {
        }
    }

    /* ==================== 贴图（原版图标） ==================== */

    /** 原版 {@code textures/mob_effect/*.png} 的贴图边长 */
    public static final float EFFECT_TEX_SIZE = 18.0f;

    /** 贴图缓存：Identifier → 解码后的 Skia Image（只缓存原版效果图标这种小图） */
    private static final Map<net.minecraft.util.Identifier, io.github.humbleui.skija.Image> IMAGES = new HashMap<>();

    /**
     * 画一张原版贴图（18×18 的效果图标之类），<b>走 Skia 画布</b>。
     *
     * <p>和几何用同一套绝对坐标 + 同一次 flush，图标不会再跟面板错位；
     * {@code size} 建议给 9 或 18（原图整数分之一），非整数缩放会糊。
     */
    public static void icon(net.minecraft.util.Identifier texture, float x, float y, float size) {
        Canvas canvas = SkiaContext.canvas();
        if (canvas == null || texture == null || size <= 0.5f) {
            return;
        }
        io.github.humbleui.skija.Image image = image(texture);
        if (image == null) {
            return;
        }
        float sy = y; // 同上：直接用 GUI 坐标
        try (Paint paint = fill(0xFFFFFFFF)) {
            canvas.drawImageRect(image,
                    Rect.makeLTRB(0.0f, 0.0f, EFFECT_TEX_SIZE, EFFECT_TEX_SIZE),
                    Rect.makeLTRB(x, sy, x + size, sy + size),
                    SamplingMode.LINEAR, paint, true);
        } catch (Throwable ignored) {
        }
    }

    /** 从资源包读一张 18×18 贴图并解码缓存；读不到返回 null（调用方画色块兜底） */
    private static io.github.humbleui.skija.Image image(net.minecraft.util.Identifier texture) {
        io.github.humbleui.skija.Image cached = IMAGES.get(texture);
        if (cached != null) {
            return cached;
        }
        try {
            var resource = net.minecraft.client.MinecraftClient.getInstance().getResourceManager().getResource(texture);
            if (resource.isEmpty()) {
                return null;
            }
            byte[] bytes;
            try (var in = resource.get().getInputStream()) {
                bytes = in.readAllBytes();
            }
            io.github.humbleui.skija.Image decoded = io.github.humbleui.skija.Image.makeFromEncoded(bytes);
            if (decoded != null) {
                IMAGES.put(texture, decoded);
            }
            return decoded;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /* ==================== 裁剪 / 保存恢复 ==================== */

    public static void save() {
        Canvas canvas = SkiaContext.canvas();
        if (canvas != null) {
            canvas.save();
        }
    }

    public static void restore() {
        Canvas canvas = SkiaContext.canvas();
        if (canvas != null) {
            canvas.restore();
        }
    }

    public static void clip(float x, float y, float w, float h, float radius) {
        Canvas canvas = SkiaContext.canvas();
        if (canvas == null || w <= 0.0f || h <= 0.0f) {
            return;
        }
        float sy = y; // 画布原点已在左上、y 向下（和 MC 的 GUI 坐标一致），这里直接用
        try {
            canvas.clipRRect(rrect(x, sy, w, h, radius), ClipMode.INTERSECT, true);
        } catch (Throwable ignored) {
        }
    }

    /* ==================== 文字（矢量字体） ==================== */

    /** 优先尝试的中文字体族（系统字体集合里按名字找） */
    private static final String[] CJK_FAMILIES = {
            "Microsoft YaHei UI", "Microsoft YaHei", "SimHei", "SimSun",
            "Noto Sans CJK SC", "Source Han Sans SC", "Meiryo", "MS Gothic"
    };

    /** 系统字体集合不可用时的兜底：直接从字体文件加载（绕过 DirectWrite 的字体集合） */
    private static final String[] CJK_FONT_FILES = {
            "C:/Windows/Fonts/msyh.ttc", "C:/Windows/Fonts/msyh.ttf",
            "C:/Windows/Fonts/simhei.ttf", "C:/Windows/Fonts/simsun.ttc",
            // Android（Pojav / 手机启动器）：中文全在 Noto 上
            "/system/fonts/NotoSansCJK-Regular.ttc",
            "/system/fonts/NotoSansCJKsc-Regular.otf",
            "/system/fonts/NotoSansSC-Regular.otf",
            "/system/fonts/DroidSansFallbackFull.ttf",
            "/system/fonts/DroidSansFallback.ttf",
            "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
            "/System/Library/Fonts/PingFang.ttc"
    };

    /** 随 jar 分发的字体资源（与 AWT 侧 {@code FontManager.BUNDLED_FONT_PATH} 同一份文件）。 */
    private static final String BUNDLED_FONT_RES = "assets/minecraft/font/font.ttf";
    private static volatile Typeface bundledTypeface;
    private static volatile boolean bundledTypefaceTried;
    /**
     * 内置字体的原始字节必须静态持有。
     *
     * <p>{@code FontMgr.makeFromData(Data)} 之后如果 Data 只是局部变量，Skia 侧的流引用一旦被
     * GC 回收，typeface 仍存在但字形数据失效 —— 表现就是文字缺笔/画成方块。句柄留着最省心。
     */
    private static volatile Data bundledFontData;

    private static final java.util.Map<Boolean, Typeface> TYPEFACES = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile boolean typefaceWarned = false;

    /**
     * 解析中文字体。多开客户端时 {@code FontMgr.getDefault()} 的 DirectWrite 字体集合可能拿不到
     * （实测：第一个实例正常，第二/三个实例只剩数字、中文全空）——字形覆盖探测 + 文件直载兜底。
     */
    private static Typeface resolveTypeface(boolean bold) {
        Typeface cached = TYPEFACES.get(bold);
        if (cached != null) {
            return cached;
        }
        // ⓪ 内置原神字体优先：手机上没有 C:/Windows/Fonts，字体集合也未必含中文，
        //    只有「从 jar 里读字节交给 Skia」这条路在所有平台都成立。
        Typeface bundled = bundledTypeface();
        if (bundled != null) {
            TYPEFACES.put(bold, bundled);
            return bundled;
        }
        FontStyle style = bold ? FontStyle.BOLD : FontStyle.NORMAL;
        Typeface found = null;
        // ① 先按名字在系统字体集合里找
        try {
            if (fontMgr == null) {
                fontMgr = FontMgr.getDefault();
            }
            for (String family : CJK_FAMILIES) {
                Typeface candidate = fontMgr.matchFamilyStyle(family, style);
                if (candidate != null && hasCjk(candidate)) {
                    found = candidate;
                    break;
                }
            }
            // ② 按字符找（bcp47 = zh-Hans）
            if (found == null) {
                Typeface candidate = fontMgr.matchFamilyStyleCharacter("", style, new String[]{"zh-Hans"}, 0x6D4B);
                if (candidate != null && hasCjk(candidate)) {
                    found = candidate;
                }
            }
        } catch (Throwable ignored) {
        }
        // ③ 字体文件直载（多开/字体集合被占用时最可靠）
        if (found == null) {
            for (String path : CJK_FONT_FILES) {
                try {
                    Typeface candidate = fontMgr.makeFromFile(path, 0);
                    if (candidate != null && hasCjk(candidate)) {
                        found = candidate;
                        if (!typefaceWarned) {
                            typefaceWarned = true;
                            org.slf4j.LoggerFactory.getLogger("tcp-skija")
                                    .warn("[tcp Skija] 系统字体集合取不到中文字体，已改用文件加载: {}", path);
                        }
                        break;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        if (found == null && !typefaceWarned) {
            typefaceWarned = true;
            org.slf4j.LoggerFactory.getLogger("tcp-skija")
                    .warn("[tcp Skija] 未找到任何中文字体，界面中文将不显示（数字/英文正常）");
        }
        if (found != null) {
            TYPEFACES.put(bold, found);
        }
        return found;
    }

    /**
     * 从 jar 内置资源造一个 Typeface（原神字体）。
     *
     * <p>只尝试一次：拿不到就返回 null，让调用方继续走系统字体集合 / 字体文件那两条老路。
     * 用 {@code FontMgr.makeFromData} 而不是 {@code makeFromFile}，因为 jar 里的资源没有文件路径。
     */
    private static Typeface bundledTypeface() {
        if (bundledTypefaceTried) {
            return bundledTypeface;
        }
        bundledTypefaceTried = true;
        try (java.io.InputStream in = Skia.class.getClassLoader().getResourceAsStream(BUNDLED_FONT_RES)) {
            if (in == null) {
                return null;
            }
            byte[] bytes = in.readAllBytes();
            if (fontMgr == null) {
                fontMgr = FontMgr.getDefault();
            }
            Data data = Data.makeFromBytes(bytes);
            Typeface typeface = fontMgr.makeFromData(data);
            if (typeface != null && hasCjk(typeface)) {
                bundledFontData = data;
                bundledTypeface = typeface;
                org.slf4j.LoggerFactory.getLogger("tcp-skija")
                        .info("[tcp Skija] 已使用内置原神字体渲染文字（{} 字节）", bytes.length);
            }
        } catch (Throwable ignored) {
        }
        return bundledTypeface;
    }

    /** 字体是否真的含中文（字形 0 = .notdef，说明缺字） */
    private static boolean hasCjk(Typeface typeface) {
        try {
            Font probe = new Font(typeface, 16.0f);
            short[] glyphs = probe.getStringGlyphs("测");
            return glyphs != null && glyphs.length > 0 && glyphs[0] != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Font font(float size, boolean bold) {
        String key = ((int) (size * 4)) + (bold ? "b" : "r");
        Font cached = FONTS.get(key);
        if (cached != null) {
            return cached;
        }
        Typeface typeface = resolveTypeface(bold);
        Font font = typeface != null ? new Font(typeface, size) : new Font();
        font.setSize(size);
        FONTS.put(key, font);
        return font;
    }

    public static float textWidth(String text, float size, boolean bold) {
        if (text == null || text.isEmpty()) {
            return 0.0f;
        }
        try {
            return font(size, bold).measureTextWidth(text);
        } catch (Throwable t) {
            return text.length() * size * 0.6f;
        }
    }

    /**
     * 让文字在竖直方向真正居中时，基线该放在哪 —— 用字体自己的度量算，不再拍脑袋。
     *
     * <p>原来的写法是 {@code centerY + size * 0.36f}（经验值），碰上"微软雅黑"这种
     * CJK 字体、升部/降部都比西文大，看起来就会偏下或偏上。
     * 正确做法：{@code baseline = centerY − (ascent + descent) / 2}
     * （ascent 是负值、descent 是正值，两者中点就是文字视觉中线）。
     */
    public static float baseline(float centerY, float size, boolean bold) {
        try {
            io.github.humbleui.skija.FontMetrics metrics = font(size, bold).getMetrics();
            if (metrics != null) {
                return centerY - (metrics._ascent + metrics._descent) * 0.5f;
            }
        } catch (Throwable ignored) {
        }
        return centerY + size * 0.36f;
    }

    /** 水平+竖直都居中地画一段文字，返回文字宽度（方便调用方继续排版）。 */
    public static float textCentered(String text, float centerX, float centerY, float size, int argb, boolean bold) {
        float width = textWidth(text, size, bold);
        text(text, centerX - width * 0.5f, baseline(centerY, size, bold), size, argb, bold);
        return width;
    }

    /** 画一段文字；{@code y} 是<b>基线</b>（GUI 逻辑像素，左上原点） */
    public static void text(String text, float x, float y, float size, int argb, boolean bold) {
        Canvas canvas = SkiaContext.canvas();
        if (canvas == null || text == null || text.isEmpty()) {
            return;
        }
        float sy = y; // 同上：直接用 GUI 坐标
        try (Paint paint = fill(argb)) {
            canvas.drawString(text, x, sy, font(size, bold), paint);
        } catch (Throwable ignored) {
        }
    }

    /* ==================== 内部 ==================== */

    private static Paint fill(int argb) {
        Paint paint = new Paint();
        paint.setAntiAlias(true);
        paint.setColor(argb);
        return paint;
    }

    private static RRect rrect(float x, float y, float w, float h, float radius) {
        return RRect.makeXYWH(x, y, w, h, Math.min(radius, Math.min(w, h) * 0.5f));
    }
}