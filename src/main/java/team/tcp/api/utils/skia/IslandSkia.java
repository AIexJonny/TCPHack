// F:/TCPHack/src/main/java/team/tcp/api/utils/skia/IslandSkia.java
package team.tcp.api.utils.skia;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import team.tcp.api.utils.render.GlassUI;
import team.tcp.mod.modules.impl.client.DynamicIsland;
import team.tcp.tcp;

/**
 * 灵动岛：Skia 绘制轻量几何，GlassUI 保留现有文字测量与绘制通路。
 * 排版缓存仅由客户端渲染线程复用；几何结束后再绘制文字，不增加提交次数。
 */
public final class IslandSkia {

    /** 状态色（与网页参考一致：good / warn / bad） */
    private static final int INFO_OK = 0xFF9DD6BA;
    private static final int INFO_WARN = 0xFFE8C08C;
    private static final int INFO_BAD = 0xFFFF9AA8;
    private static final int LABEL_COLOR = 0xB3FFFFFF;
    /** 标签与数值之间的间距 */
    private static final float LABEL_GAP = 3.0f;
    /** 时间这类"中性"数值的颜色（不参与状态点判色） */
    private static final int INFO_DIM = 0xD9FFFFFF;
    /** 状态点占位系数 */
    private static final float DOT_SLOT = 2.5f;
    private static final int MAX_ITEMS = 6;
    private static final float MIN_GAP = 7.0f;
    private static final float MAX_GAP = 10.0f;
    /** 时钟只在主线程用，静态复用；带 Locale 防止某些系统语言下变成阿拉伯数字 */
    private static final SimpleDateFormat CLOCK = new SimpleDateFormat("HH:mm", Locale.ROOT);

    private static final Date CLOCK_DATE = new Date();
    private static final Layout LAYOUT = new Layout();
    private static long clockMinute = Long.MIN_VALUE;
    private static String clockText = "";
    private static boolean failedLogged;

    private IslandSkia() {
    }

    /** 0.5~1.0 的余弦脉冲 */
    private static float pulse(long periodMs) {
        if (periodMs <= 0L) {
            return 1.0f;
        }
        double phase = (System.currentTimeMillis() % periodMs) / (double) periodMs;
        return 0.5f + 0.5f * (float) Math.cos(phase * Math.PI * 2.0);
    }

    /** 这一帧能不能走 Skia（开关 + 原生库探针） */
    public static boolean available(DynamicIsland module) {
        return module != null && module.skia.getValue() && SkiaContext.isAvailable();
    }

    /* ==================== 排版结果（几何与文字共用一套坐标） ==================== */

    /** 一帧的排版：先算完，再分两趟画（Skia 几何 / 原版文字） */
    private static final class Layout {
        int count;
        final String[] labels = new String[MAX_ITEMS];
        final String[] values = new String[MAX_ITEMS];
        final int[] colors = new int[MAX_ITEMS];
        final float[] labelX = new float[MAX_ITEMS];
        final float[] valueX = new float[MAX_ITEMS];
        final float[] separators = new float[MAX_ITEMS];
        final float[] labelWidth = new float[MAX_ITEMS];
        final float[] valueWidth = new float[MAX_ITEMS];
        float x;
        float y;
        float width;
        float height;
        float radius;
        float textY;
        float dotX;
        float dotY;
        float dotRadius;
        int dotColor;
    }

    /**
     * 画一帧。
     *
     * @return true = 已经画完（调用方不要再画旧通路）；false = 没画成，请回退
     */
    public static boolean render(DrawContext context, DynamicIsland module) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.options.hudHidden) {
            return false;
        }
        Layout layout = layout(module, mc);
        if (layout == null || layout.count <= 0) {
            return false;
        }
        // 1) 几何走 Skia（圆角/描边/高光/状态点/分隔线），画完在 end() 里 flush
        // 2) 文字走原版 textRenderer，画在 flush 之后，天然压在几何上
        //    —— Skia 的 drawString 在当前 GL 环境下只描得出每段前几个字形，不能用
        GlassUI.begin();
        try {
            if (!GlassUI.skia()) {
                return false;
            }
            drawGeometry(module, layout);
        } catch (Throwable t) {
            if (!failedLogged) {
                failedLogged = true;
                System.err.println("[tcp Client] Skia 灵动岛渲染失败，本次回退自研通路: " + t);
                t.printStackTrace();
            }
            return false;
        } finally {
            GlassUI.end();
        }
        drawText(context, layout);
        return true;
    }

    /* ==================== 1. 排版 ==================== */

    private static Layout layout(DynamicIsland module, MinecraftClient mc) {
        Layout l = LAYOUT;
        String[] labels = l.labels;
        String[] values = l.values;
        int[] colors = l.colors;
        int count = 0;

        if (module.infoName.getValue()) {
            labels[count] = "ID";
            values[count] = mc.player.getGameProfile().getName();
            colors[count] = 0xFFFFFFFF;
            ++count;
        }
        if (module.infoFps.getValue() && tcp.FPS != null) {
            int fps = tcp.FPS.getFps();
            labels[count] = "FPS";
            values[count] = Integer.toString(fps);
            colors[count] = fps >= 144 ? INFO_OK : (fps >= 60 ? INFO_WARN : INFO_BAD);
            ++count;
        }
        if (module.infoPing.getValue() && mc.getNetworkHandler() != null) {
            PlayerListEntry entry = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
            if (entry != null) {
                int ping = entry.getLatency();
                labels[count] = "PING";
                values[count] = Integer.toString(ping);
                colors[count] = ping < 80 ? INFO_OK : (ping < 200 ? INFO_WARN : INFO_BAD);
                ++count;
            }
        }
        if (module.infoTps.getValue() && tcp.SERVER != null) {
            float tps = tcp.SERVER.getCurrentTPS();
            labels[count] = "TPS";
            values[count] = String.format(Locale.ROOT, "%.1f", tps);
            colors[count] = tps >= 19.5f ? INFO_OK : (tps >= 15.0f ? INFO_WARN : INFO_BAD);
            ++count;
        }
        if (module.infoTime.getValue()) {
            // 时间没有标签（设计稿里就是纯数字），也不算状态色
            labels[count] = "";
            long now = System.currentTimeMillis();
            long minute = now / 60_000L;
            if (minute != clockMinute) {
                CLOCK_DATE.setTime(now);
                clockText = CLOCK.format(CLOCK_DATE);
                clockMinute = minute;
            }
            values[count] = clockText;
            colors[count] = INFO_DIM;
            ++count;
        }
        if (count <= 0) {
            return null;
        }

        // ---------- 尺寸 ----------
        // [DangoMusic 兼容] 以 MusicMod 的 Scale 为准；没装时等于原来的 Height
        float height = module.effectiveHeight();
        float pad = Math.max(7.0f, Math.min(11.0f, height * 0.28f));
        float dotRadius = Math.max(1.5f, Math.min(2.0f, height * 0.065f));
        float dotSlot = dotRadius * DOT_SLOT;
        float gap = Math.max(MIN_GAP, Math.min(MAX_GAP, height * 0.28f));

        // ---------- 文字宽度：原版字体 ----------
        float[] labelWidth = l.labelWidth;
        float[] valueWidth = l.valueWidth;
        float content = 0.0f;
        for (int i = 0; i < count; ++i) {
            // 量宽和画字必须是同一套：GlassUI.textWidth 内部就是原版 textRenderer.getWidth
            labelWidth[i] = labels[i] == null || labels[i].isEmpty() ? 0.0f : GlassUI.textWidth(labels[i]);
            valueWidth[i] = GlassUI.textWidth(values[i]);
            content += labelWidth[i] + valueWidth[i];
            if (labelWidth[i] > 0.5f) {
                content += LABEL_GAP;
            }
            if (i > 0) {
                content += gap;
            }
        }
        float width = content + dotSlot + gap + pad * 2.0f;

        float screenWidth = mc.getWindow().getScaledWidth();
        // [DangoMusic 兼容] 偏移同样以 MusicMod 的 Scale 为主
        float x = (screenWidth - width) * 0.5f + module.effectiveXOffset();
        if (module.anchor.getValue() == DynamicIsland.Anchor.Left) {
            x = module.effectiveXOffset();
        } else if (module.anchor.getValue() == DynamicIsland.Anchor.Right) {
            x = screenWidth - width - module.effectiveXOffset();
        }
        float y = module.effectiveYOffset();

        l.count = count;
        l.x = x;
        l.y = y;
        l.width = width;
        l.height = height;
        l.radius = height * 0.5f;
        // 文字整体垂直居中：原版字体 9px，取整后不会出现"半个像素"的虚边
        l.textY = Math.round(y + (height - GlassUI.lineHeight()) * 0.5f);

        // ---------- 逐项游标 ----------
        float total = content + dotSlot + gap;
        float cursor = x + (width - total) * 0.5f;
        float dotCenterX = cursor + dotSlot * 0.5f;
        cursor += dotSlot + gap;
        for (int i = 0; i < count; ++i) {
            if (i > 0) {
                l.separators[i] = cursor - gap * 0.5f;
            }
            if (labelWidth[i] > 0.5f) {
                l.labelX[i] = cursor;
                cursor += labelWidth[i] + LABEL_GAP;
            }
            l.valueX[i] = cursor;
            cursor += valueWidth[i];
            if (i < count - 1) {
                cursor += gap;
            }
        }

        // ---------- 状态点颜色：只认 warn/bad，低于 1/3 血强制红 ----------
        int accent = module.themeColor.getValue().getRGB();
        int dotColor = accent;
        for (int i = 0; i < count; ++i) {
            if (colors[i] == INFO_WARN || colors[i] == INFO_BAD) {
                dotColor = colors[i];
                if (dotColor == INFO_BAD) {
                    break;
                }
            }
        }
        if (mc.player.getHealth() / Math.max(1.0f, mc.player.getMaxHealth()) < 0.34f) {
            dotColor = INFO_BAD;
        }
        l.dotColor = dotColor;
        l.dotX = dotCenterX;
        l.dotY = y + height * 0.5f;
        l.dotRadius = dotRadius;
        return l;
    }

    /* ==================== 2. Skia 几何 ==================== */

    private static void drawGeometry(DynamicIsland module, Layout l) {
        float x = l.x;
        float y = l.y;
        float width = l.width;
        float height = l.height;
        float radius = l.radius;
        float innerRadius = Math.max(0.5f, radius - 1.0f);
        float innerW = width - 2.0f;

        int accent = module.themeColor.getValue().getRGB();
        boolean glass = module.liquidGlass.getValue();
        int body;
        if (glass) {
            int alpha = Math.max(0, Math.min(235, (int) (module.glassOpacity.getValue() * 2.55)));
            body = alpha << 24 | module.glassTint.getValue().getRGB() & 0xFFFFFF;
        } else {
            body = module.backgroundColor.getValue().getRGB();
        }

        // 保留 Glow 开关，用单层细轮廓替代两次高斯阴影。
        if (module.glow.getValue()) {
            Skia.roundedRectOutline(x - 1.0f, y - 1.0f, width + 2.0f, height + 2.0f,
                    radius + 1.0f, 1.0f, 0x20FFFFFF, 0x10FFFFFF);
        }
        Skia.roundedRect(x, y, width, height, radius, body);

        // 对角光（网页版 ::before 的 135° 高光）
        Skia.save();
        Skia.clip(x, y, width, height, radius);
        Skia.roundedRectDiagonal(x + 1.0f, y + 1.0f, width * 0.62f, height - 2.0f, innerRadius, 0x18FFFFFF, 0x00FFFFFF);
        // 下缘内侧暗影：玻璃有厚度
        Skia.roundedRect(x + 1.0f, y + height * 0.58f, innerW, height * 0.42f - 1.0f, innerRadius,
                glass ? 0x0E3A4A5E : 0x1A000000);
        // 左侧主题色内发光
        Skia.roundedRectGradient(x + 1.0f, y + 1.0f, innerW, height - 2.0f, innerRadius,
                0x0C << 24 | accent & 0xFFFFFF, 0x00000000);
        // 贴着上沿的一道白色高光
        float sheenInset = radius * 0.80f;
        if (width - sheenInset * 2.0f > 6.0f) {
            Skia.roundedRectGradient(x + sheenInset, y + 1.0f, width - sheenInset * 2.0f, 1.0f, 0.5f,
                    0x00FFFFFF, 0x2AFFFFFF);
        }
        Skia.restore();

        // 描边：真 stroke + 135° 渐变（左上亮 → 右下暗），内描边不会戳到面板外
        Skia.roundedRectOutline(x, y, width, height, radius, 1.0f,
                glass ? 0x48FFFFFF : 0x38FFFFFF, glass ? 0x1AFFFFFF : 0x14FFFFFF);

        // 状态点：淡环跟着呼吸（异常状态要看得出来），正常时保持常亮
        int rgb = l.dotColor & 0xFFFFFF;
        float breath = l.dotColor == INFO_BAD || l.dotColor == INFO_WARN ? 0.55f + 0.45f * pulse(1200L) : 1.0f;
        Skia.circle(l.dotX, l.dotY, l.dotRadius * 2.0f, (int) (0x28 * breath) << 24 | rgb);
        Skia.circle(l.dotX, l.dotY, l.dotRadius, 0xFF << 24 | rgb);

        // 分隔线保持低对比，避免抢占信息层级。
        for (int i = 1; i < l.count; ++i) {
            Skia.rect(Math.round(l.separators[i]), y + height * 0.35f, 1.0f, height * 0.30f, 0x26FFFFFF);
        }
    }

    /* ==================== 3. 文字（保留 GlassUI 字体通路） ==================== */

    private static void drawText(DrawContext context, Layout l) {
        // 此时 GlassUI.end() 已经把几何 flush 到帧缓冲，文字走原版通路画在几何之上。
        // l.textY 是面板内的真实 top（原版字体左上原点、y 向下），和几何同一套 GUI 坐标。
        for (int i = 0; i < l.count; ++i) {
            if (l.labels[i] != null && !l.labels[i].isEmpty()) {
                GlassUI.text(context, l.labels[i], l.labelX[i], l.textY, LABEL_COLOR, false);
            }
            GlassUI.text(context, l.values[i], l.valueX[i], l.textY, l.colors[i], false);
        }
    }
}
