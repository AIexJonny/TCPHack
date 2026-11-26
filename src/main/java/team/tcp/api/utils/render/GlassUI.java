// F:/TCPHack/src/main/java/team/tcp/api/utils/render/GlassUI.java
package team.tcp.api.utils.render;

import java.awt.Color;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import team.tcp.api.utils.skia.Skia;
import team.tcp.api.utils.skia.SkiaContext;

/**
 * 玻璃拟态 HUD 小部件工具。
 *
 * <p><b>两套绘制通路，同一份 API：</b>
 * <ul>
 *   <li>{@link #begin()}/{@link #end()} 之间的几何（面板/色条/进度条）走 <b>Skia</b>
 *       —— 抗锯齿的圆角与描边，和灵动岛同一套依赖，1px 边不再出现锯齿台阶；</li>
 *   <li>不在 Skia 块里时自动退回 {@link Render2DUtil} 合批矩形，老代码不用改。</li>
 * </ul>
 *
 * <p><b>文字与图标也走同一个 Skia 画布</b>（{@link #begin()} ~ {@link #end()} 区间内）。
 * 原因：{@code DrawContext.drawText}/{@code drawTexture} 紧跟一次 Skia 块之后会被画到
 * 屏幕另一侧（实测：灵动岛文字跑到屏幕底部、按 516−y−9 落点），而 Skia 画布是绝对坐标，
 * 几何与文字同源就永远不会错位。Skia 不可用时仍退回原版 {@code textRenderer}/{@code drawTexture}。
 * <b>图标一律用游戏自带贴图</b>：药水效果走 {@code minecraft:textures/mob_effect/<id>.png}
 * （18×18，原版就有），物品相关走物品本身（{@link DrawContext#drawItem}）。
 *
 * <p><b>用法</b>：先 {@code begin()}，把所有几何画完 {@code end()}，再画文字与图标
 * （贴图会打断 Skia 块，混着画会让后画的几何盖住先画的文字）。
 */
public final class GlassUI {

    /** 主文字（纯白） */
    public static final int TEXT = 0xFFFFFFFF;
    /** 次要文字（85% 白） */
    public static final int TEXT_DIM = 0xD9FFFFFF;
    /** 辅助文字（60% 白） */
    public static final int TEXT_SUB = 0x99FFFFFF;

    /** 状态色三档，与灵动岛同一套（good / warn / bad） */
    public static final int OK = 0xFF4FFF8A;
    public static final int WARN = 0xFFFFB44F;
    public static final int BAD = 0xFFFF5B5B;

    /** 主题强调色（粉色系，与 ClickGUI 默认主题一致） */
    public static final int ACCENT = 0xFFFF8AA8;
    /** 抗性/护盾用的浅蓝，避免整屏只剩粉色 */
    public static final int SHIELD = 0xFF8ECAE6;

    /** 原版药水效果图标的贴图尺寸（mob_effect/*.png 固定 18×18） */
    public static final int EFFECT_TEX_SIZE = 18;

    /** 原版字体一行的高度（1.9+ 的 ascent/descent 合计固定 9px） */
    public static final float LINE_HEIGHT = 9.0f;

    /**
     * HUD 卡片底色（含 alpha 浓度）。
     *
     * <p>由 HUD 的「卡片底色」设置每帧写进来：三个卡片面板（信息/模块列表、文字雷达、药水列表）
     * 共用这一个颜色，避免同屏一深一浅。默认值是偏蓝的石板色 —— 早先写死 0x8A0E0F14（近黑）
     * 在暗场景里会整块糊成黑洞，业主 m10085「这个颜色不太对，感觉相比之前感觉好暗」。
     */
    private static int cardBody = 0x961C202C;

    /** 设置卡片底色 */
    public static void setCardBody(int argb) {
        cardBody = argb;
    }

    /** 当前卡片底色 */
    public static int cardBody() {
        return cardBody;
    }

    /** 文字提亮量（0~1，把颜色朝白色混，保留色相）。HUD 的「文字提亮」写进来 */
    private static float textLift;

    /** 设置文字提亮（夹在 0~0.6，再高就把主题色洗成白色了） */
    public static void setTextLift(float lift) {
        textLift = Math.max(0.0f, Math.min(0.6f, lift));
    }

    /** 把颜色朝白色混 {@code amount}（0 = 原色，1 = 纯白），alpha 保持不变 */
    public static int lift(int argb, float amount) {
        if (amount <= 0.0f) {
            return argb;
        }
        float k = Math.min(1.0f, amount);
        int a = argb >>> 24 & 0xFF;
        int r = argb >>> 16 & 0xFF;
        int g = argb >>> 8 & 0xFF;
        int b = argb & 0xFF;
        r = Math.round(r + (255 - r) * k);
        g = Math.round(g + (255 - g) * k);
        b = Math.round(b + (255 - b) * k);
        return a << 24 | r << 16 | g << 8 | b;
    }

    private GlassUI() {
    }

    /* ==================== Skia 绘制块 ==================== */

    /** 当前嵌了几层 Skia 块（只有 0 → 1 时才真的建帧/存 GL 状态） */
    private static int depth;
    /** 本轮 Skia 帧是否真的建立成功（失败就整块退回 Render2DUtil） */
    private static boolean frameReady;

    /**
     * 进入 Skia 几何绘制块。
     * <p><b>必须在同一帧里成对调用 {@link #end()}</b>，否则会把 GL 状态留在 Skia 手里。
     */
    public static void begin() {
        if (depth == 0) {
            frameReady = SkiaContext.beginFrame();
            if (frameReady) {
                SkiaContext.pushGlState();
            }
        }
        depth++;
    }

    /** 退出 Skia 几何绘制块 */
    public static void end() {
        if (depth <= 0) {
            depth = 0;
            frameReady = false;
            return;
        }
        depth--;
        if (depth == 0 && frameReady) {
            SkiaContext.popGlState();
            frameReady = false;
        }
    }

    /** 当前是否处在「Skia 可用」的绘制块里 */
    public static boolean skia() {
        return depth > 0 && frameReady;
    }

    /* ==================== 颜色小工具 ==================== */

    /** 拼一个 ARGB：{@code alpha} 是 0~255 的不透明度，{@code rgb} 只看低 24 位 */
    public static int rgba(int alpha, int rgb) {
        return (clamp(alpha, 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    /** 把颜色的 alpha 换掉 */
    public static int withAlpha(int argb, int alpha) {
        return (clamp(alpha, 0, 255) << 24) | (argb & 0xFFFFFF);
    }

    /** 按比例缩放颜色的 alpha（用于淡入淡出/脉冲） */
    public static int scaleAlpha(int argb, float factor) {
        int a = (int) (((argb >>> 24) & 0xFF) * clamp01(factor));
        return (clamp(a, 0, 255) << 24) | (argb & 0xFFFFFF);
    }

    /** 感知亮度提亮：效果本色偏暗时（失明近黑）保证在深色底上还能读 */
    public static int brighten(int argb, int minLuma) {
        int rgb = argb & 0xFFFFFF;
        int r = rgb >> 16 & 0xFF;
        int g = rgb >> 8 & 0xFF;
        int b = rgb & 0xFF;
        int luma = (r * 299 + g * 587 + b * 114) / 1000;
        if (luma >= minLuma) {
            return argb;
        }
        float t = (minLuma - luma) / (float) minLuma * 0.7f;
        r = (int) (r + (255 - r) * t);
        g = (int) (g + (255 - g) * t);
        b = (int) (b + (255 - b) * t);
        return (argb & 0xFF000000) | r << 16 | g << 8 | b;
    }

    /** 周期脉冲系数：0.5~1.0 之间来回，{@code periodMs} 是完整周期 */
    public static float pulse(long periodMs) {
        if (periodMs <= 0L) {
            return 1.0f;
        }
        double phase = (System.currentTimeMillis() % periodMs) / (double) periodMs;
        return 0.5f + 0.5f * (float) Math.cos(phase * Math.PI * 2.0);
    }

    public static int clamp(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }

    public static float clamp01(float v) {
        return v < 0.0f ? 0.0f : (v > 1.0f ? 1.0f : v);
    }

    /* ==================== 面板 / 色条 / 进度条 ==================== */

    /**
     * 玻璃底板：半透明深色圆角 + 上沿 1px 高光 + 1px 半透明描边。
     *
     * @param body 底板颜色（自带 alpha，通常 0x8C10121A 这种）
     */
    public static void panel(MatrixStack ms, float x, float y, float width, float height, float radius, int body) {
        if (width <= 0.5f || height <= 0.5f) {
            return;
        }
        float r = Math.min(radius, Math.min(width, height) * 0.5f);
        // 描边/高光的 alpha 跟着底色走：卡片调到很淡时不会只剩一圈硬白线
        int bodyAlpha = body >>> 24 & 0xFF;
        int lineAlpha = clamp(Math.round(bodyAlpha * 0.42f), 0x12, 0xFF);
        int sheenAlpha = clamp(Math.round(bodyAlpha * 0.16f), 0x08, 0xFF);
        int line = lineAlpha << 24 | 0xFFFFFF;
        int sheen = sheenAlpha << 24 | 0xFFFFFF;
        if (skia()) {
            Skia.roundedRect(x, y, width, height, r, body);
            // 上沿高光：只在圆角内侧画，避免直角戳出圆角
            if (height > 4.0f && width > r * 2.0f) {
                Skia.roundedRect(x + r * 0.6f, y + 0.5f, width - r * 1.2f, 1.0f, 0.5f, sheen);
            }
            Skia.roundedRectOutline(x, y, width, height, r, 1.0f, line, line);
            return;
        }
        Render2DUtil.drawRoundedRect(ms, x, y, width, height, r, new Color(body, true), 8);
        if (height > 4.0f && width > r * 2.0f) {
            Render2DUtil.rectFilled(ms, x + r * 0.6f, y + 0.5f, x + width - r * 0.6f, y + 1.5f, sheen);
        }
        Render2DUtil.drawRoundedStroke(ms, x, y, width, height, r, new Color(line, true), 8);
    }

    /** 左侧色条（设计稿里好友=绿、近敌=红那种）：宽度固定 2px 左右 */
    public static void strip(MatrixStack ms, float x, float y, float width, float height, int color) {
        if (height <= 0.5f || width <= 0.2f) {
            return;
        }
        // 圆角必须按「短边」算：纵向色条宽 2 → r=1；横向分隔线高 0.5 → r=0.25。
        // 早先统一用 width*0.5f，横线会被算成一个巨长的胶囊、两端缩成尖角。
        float r = Math.min(width, height) * 0.5f;
        if (skia()) {
            Skia.roundedRect(x, y, width, height, r, color);
            return;
        }
        Render2DUtil.drawRoundedRect(ms, x, y, width, height, r, new Color(color, true), 4);
    }

    /** 进度条：底轨 + 前景（圆角胶囊，进度很小时也不会缩成一条线） */
    public static void bar(MatrixStack ms, float x, float y, float width, float height, float progress, int fg, int track) {
        if (width <= 0.5f || height <= 0.2f) {
            return;
        }
        float r = height * 0.5f;
        float p = clamp01(progress);
        float w = p <= 0.0f ? 0.0f : Math.max(height, width * p);
        if (skia()) {
            Skia.roundedRect(x, y, width, height, r, track);
            if (w > 0.0f) {
                Skia.roundedRect(x, y, w, height, r, fg);
            }
            return;
        }
        Render2DUtil.drawRoundedRect(ms, x, y, width, height, r, new Color(track, true), 6);
        if (w > 0.0f) {
            Render2DUtil.drawRoundedRect(ms, x, y, w, height, r, new Color(fg, true), 6);
        }
    }

    /* ==================== 图标（全部取游戏内贴图） ==================== */

    /**
     * 按原版药水效果图标贴图。<b>不自己画图标</b>：直接拿 {@code mob_effect/<id>.png}。
     *
     * @return 地图里找不到对应贴图时返回 null，调用方画个色块兜底
     */
    public static Identifier effectIcon(StatusEffect effect) {
        if (effect == null) {
            return null;
        }
        Identifier id = Registries.STATUS_EFFECT.getId(effect);
        if (id == null) {
            return null;
        }
        return Identifier.of(id.getNamespace(), "textures/mob_effect/" + id.getPath() + ".png");
    }

    /**
     * 画一张 18×18 的原版效果图标。
     *
     * <p><b>{@code size} 请给 9 或 18（贴图整数倍）</b>：18→11 这种非整数缩放会在
     * nearest 采样下丢行丢列，图标看起来"被裁了一半"。
     */
    public static void icon(DrawContext context, Identifier texture, float x, float y, float size) {
        if (texture == null || size <= 0.5f) {
            return;
        }
        // 贴图一律走原版 drawTexture。
        // Skia 那条通路（Skia.icon → canvas.drawImageRect）实测画出来是彩色噪点，
        // 和 Skia 文字只描出前几个字形是同一类问题；原版贴图通路 100% 正确。
        // 贴图不是纯色几何：必须先提交攒下的矩形，否则图标会被面板盖住
        Render2DUtil.flushBatch();
        int s = Math.max(1, Math.round(size));
        boolean pushed = pushScreenSpace(context);
        try {
            context.drawTexture(texture, Math.round(x), Math.round(y), 0.0f, 0.0f, s, s, EFFECT_TEX_SIZE, EFFECT_TEX_SIZE);
            flushNow(context);
        } finally {
            popScreenSpace(context, pushed);
        }
    }

    /** 图标贴图拿不到时的兜底：一个带效果本色的圆点 */
    public static void iconFallback(MatrixStack ms, float x, float y, float size, int color) {
        Render2DUtil.drawCircle(ms, x + size * 0.5f, y + size * 0.5f, size * 0.45f, new Color(color, true), 12);
    }

    /* ==================== 环境矩阵纠偏 ==================== */

    /**
     * 把 {@code context} 的环境矩阵临时抵消成「屏幕空间」。
     *
     * <p>HUD 链路上有模块在 {@code getMatrices()} 上 push 了平移/缩放却漏了 pop，
     * 之后所有走 {@code DrawContext.drawText} 的内容都会整体偏移（几何走 Skia，用的是画布
     * 绝对坐标，所以看不出来）。这里统一反向补偿一次，保证传入的 (x,y) 一定是真实 GUI
     * 坐标；环境矩阵本来就干净时直接返回，零开销。
     *
     * @return true 表示压了一层矩阵，调用方必须在 finally 里 {@link #popScreenSpace}
     */
    private static boolean pushScreenSpace(DrawContext context) {
        MatrixStack ms = context.getMatrices();
        Matrix4f m = ms.peek().getPositionMatrix();
        float sx = Math.abs(m.m00()) < 1.0E-4f ? 1.0f : m.m00();
        float sy = Math.abs(m.m11()) < 1.0E-4f ? 1.0f : m.m11();
        float tx = m.m30();
        float ty = m.m31();
        boolean clean = Math.abs(tx) < 1.0E-3f && Math.abs(ty) < 1.0E-3f
            && Math.abs(sx - 1.0f) < 1.0E-4f && Math.abs(sy - 1.0f) < 1.0E-4f;
        if (clean) {
            return false;
        }
        ms.push();
        ms.translate(-tx / sx, -ty / sy, 0.0f);
        ms.scale(1.0f / sx, 1.0f / sy, 1.0f);
        return true;
    }

    private static void popScreenSpace(DrawContext context, boolean pushed) {
        if (pushed) {
            context.getMatrices().pop();
        }
    }

    /* ==================== 文字度量 / 绘制 ==================== */

    /** 统一的文字字号（GUI 逻辑像素）。原版字体原生就是 9px，非整数倍缩放会变糊 */
    public static final float TEXT_SIZE = 9.0f;

    /** 文字整体缩放（HUD 的「文字缩放」设置写进来；1.0 = 9px） */
    private static float textScale = 1.0f;

    /** 设置文字整体缩放，范围夹在 0.5~2.0，避免糊字或撑爆卡片 */
    public static void setTextScale(float scale) {
        textScale = Math.max(0.5f, Math.min(2.0f, scale));
    }

    /** 当前实际字号（取整，非整数字号会把矢量字渲染糊） */
    public static float textSize() {
        return Math.max(6.0f, Math.round(TEXT_SIZE * textScale));
    }


    /** 去掉 § 颜色码，只留真正会被画出来的字符（量宽度必须用它，否则 "§7[" 会被算进宽度） */
    public static String stripCodes(String text) {
        if (text == null) {
            return "";
        }
        if (text.indexOf('\u00a7') < 0) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\u00a7' && i + 1 < text.length()) {
                i++;
                continue;
            }
            sb.append(ch);
        }
        return sb.toString();
    }

    /**
     * 文字宽度。
     *
     * <p>量宽必须和画字同源：文字现在一律走原版 {@code textRenderer}，
     * 所以这里也用它量（不要换回 Skia 的 {@code measureTextWidth}，两套字体字宽不一样）。
     */
    public static float textWidth(String text) {
        if (text == null || text.isEmpty()) {
            return 0.0f;
        }
        String plain = stripCodes(text);
        if (plain.isEmpty()) {
            return 0.0f;
        }
        // 量宽必须和画字同源：画字走原版 textRenderer，这里也只能用它
        float w = MinecraftClient.getInstance().textRenderer.getWidth(plain);
        float size = textSize();
        return Math.abs(size - TEXT_SIZE) < 0.01f ? w : w * (size / TEXT_SIZE);
    }

    /** 一行文字的高度（度量与行高都按 9 算，和 Skia 字号一致） */
    public static float lineHeight() {
        return textSize();
    }

    /**
     * 画一行文字。
     *
     * <p><b>一律走原版 {@code textRenderer}</b>，和 Skia 几何分开两条通路：
     * 几何（圆角/描边/色条/进度条）用 Skia 画，画完在 {@link #end()} 里 flush；
     * 文字与图标在这之后用原版通路画，天然落在几何之上，且像素级清晰。
     *
     * <p>之所以不让 Skia 画字：实测 {@code canvas.drawString} 在本工程的 GL 环境下
     * 只会描出字符串的前几个字形（灵动岛「MissKingster396」只画出「Mi」，
     * 中文效果名几乎全丢），而同一帧里走原版通路的模块列表文字完全正常。
     * 原版通路还原生支持 {@code §} 颜色码与中文，不必自己解析。
     */
    public static void text(DrawContext context, String text, float x, float y, int color, boolean shadow) {
        if (text == null || text.isEmpty()) {
            return;
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        float size = textSize();
        // 提亮只作用于卡片文字：暗背景下 9px 细笔画看着发灰（业主 m10085），
        // 朝白色混一点既保留色相又把笔画拔出来
        color = lift(color, textLift);
        MatrixStack ms = context.getMatrices();
        boolean pushed = pushScreenSpace(context);
        try {
            if (Math.abs(size - TEXT_SIZE) < 0.01f) {
                context.drawText(mc.textRenderer, text, Math.round(x), Math.round(y), color, shadow);
            } else {
                // 文字缩放：整行连同阴影一起缩放，宽度用 textWidth() 同一套系数算
                float k = size / TEXT_SIZE;
                ms.push();
                ms.translate(x, y, 0.0f);
                ms.scale(k, k, 1.0f);
                context.drawText(mc.textRenderer, text, 0, 0, color, shadow);
                ms.pop();
            }
        } finally {
            popScreenSpace(context, pushed);
        }
    }

    /** 立刻提交 DrawContext 的立即模式缓冲，避免后续 Skia 绘制与它交换顺序 */
    private static void flushNow(DrawContext context) {
        try {
            context.draw();
        } catch (Throwable ignored) {
        }
    }

    /** 带阴影地画一行文字 */
    public static void text(DrawContext context, String text, float x, float y, int color) {
        text(context, text, x, y, color, true);
    }
}
