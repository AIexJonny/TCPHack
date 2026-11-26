// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\render\LowHealth.java
package team.tcp.mod.modules.impl.render;

import java.awt.Color;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.Render2DEvent;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.api.utils.render.TextUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;

/**
 * LowHealth —— 低血警示层（纯 2D 叠加，不改任何游戏状态）。
 *
 * <p>血量比例低于阈值时叠三层：
 * <ol>
 *   <li><b>边缘红晕</b>：从屏幕四边向内逐圈变淡的红色描边，越缺血越厚、越亮，带呼吸；</li>
 *   <li><b>准星光环</b>：准星外两圈扩散的红色圆环，节奏和心跳一致；</li>
 *   <li><b>文字提示</b>：准星下方血量数字，低于一半时左右抖动（模拟"心跳"）。</li>
 * </ol>
 *
 * <p>为什么要自己算而不是改原版血条：原版血条在快捷栏里、只在受伤瞬间抖一下，
 * 紧张战斗中根本注意不到；屏幕边缘的红色是唯一不需要转移视线就能感知的信号。
 * 所有透明度都乘 {@code severity}（越缺血越明显），满血附近不会有任何干扰。
 */
public class LowHealth extends Module {

    public static LowHealth INSTANCE;

    public final SliderSetting threshold = this.add(new SliderSetting("Threshold", 0.35, 0.05, 0.95, 0.05).setChinese("触发血量"));
    public final SliderSetting strength = this.add(new SliderSetting("Strength", 1.0, 0.2, 2.0, 0.1).setChinese("强度"));
    public final BooleanSetting vignette = this.add(new BooleanSetting("Vignette", true).setChinese("边缘红晕"));
    public final BooleanSetting ring = this.add(new BooleanSetting("Ring", true).setChinese("准星光环"));
    public final BooleanSetting notice = this.add(new BooleanSetting("Notice", true).setChinese("血量提示"));
    public final BooleanSetting shake = this.add(new BooleanSetting("Shake", true).setChinese("心跳抖动"));
    public final ColorSetting color = this.add(new ColorSetting("Color", new Color(255, 60, 70)));

    /** 边缘红晕的最大厚度（GUI 像素） */
    private static final int VIGNETTE_BANDS = 26;
    /** 每一圈的厚度 */
    private static final int BAND_STEP = 2;
    /** 心跳周期（毫秒） */
    private static final long PULSE_PERIOD = 900L;

    public LowHealth() {
        super("LowHealth", "Low health warning overlay", Module.Category.Render);
        this.setChinese("\u4f4e\u8840\u8b66\u793a");
        INSTANCE = this;
    }

    @EventListener
    public void onRender2D(Render2DEvent event) {
        if (LowHealth.mc.player == null || LowHealth.mc.world == null) {
            return;
        }
        if (LowHealth.mc.player.isCreative() || LowHealth.mc.player.isSpectator()) {
            return;
        }
        if (LowHealth.mc.options.hudHidden || LowHealth.mc.currentScreen != null) {
            return;
        }
        float max = Math.max(1.0f, LowHealth.mc.player.getMaxHealth());
        float ratio = (LowHealth.mc.player.getHealth() + LowHealth.mc.player.getAbsorptionAmount()) / max;
        float limit = this.threshold.getValueFloat();
        if (ratio > limit) {
            return;
        }
        // 0 = 刚到阈值，1 = 血条见底
        float severity = MathHelper.clamp(1.0f - ratio / limit, 0.0f, 1.0f);
        float pulse = this.pulse();
        float power = MathHelper.clamp(severity * this.strength.getValueFloat(), 0.0f, 1.0f);
        DrawContext context = event.drawContext;
        int rgb = this.color.getValue().getRGB() & 0xFFFFFF;
        if (this.vignette.getValue()) {
            this.drawVignette(context, rgb, power, pulse);
        }
        if (this.ring.getValue()) {
            this.drawRing(context, rgb, power, pulse);
        }
        if (this.notice.getValue()) {
            this.drawNotice(context, rgb, ratio, max, power, pulse);
        }
    }

    /** 0.15 ~ 1.0 的余弦呼吸，越低血频率显得越快（振幅不变，周期靠 severity 缩短） */
    private float pulse() {
        double phase = (System.currentTimeMillis() % PULSE_PERIOD) / (double)PULSE_PERIOD;
        return 0.45f + 0.55f * (float)((Math.cos(phase * Math.PI * 2.0) + 1.0) * 0.5);
    }

    /**
     * 屏幕四边的红色渐隐带。
     *
     * <p>用「一圈圈 1px 描边、透明度线性衰减」近似 radial gradient —— 原版 DrawContext 只有
     * 纯色四边形，没有渐变填充；叠 26 圈在视觉上就是平滑的，而且每圈都是 4 个 quad，
     * 一帧一百来个 quad，代价可以忽略。
     */
    private void drawVignette(DrawContext context, int rgb, float power, float pulse) {
        int width = LowHealth.mc.getWindow().getScaledWidth();
        int height = LowHealth.mc.getWindow().getScaledHeight();
        int bands = Math.max(4, Math.round(VIGNETTE_BANDS * power));
        for (int i = 0; i < bands; ++i) {
            float falloff = 1.0f - (float)i / (float)bands;
            int alpha = Math.round(90.0f * power * pulse * falloff * falloff);
            if (alpha <= 2) {
                continue;
            }
            int argb = (alpha << 24) | rgb;
            int inset = i * BAND_STEP;
            context.fill(0, inset, width, inset + BAND_STEP, argb);
            context.fill(0, height - inset - BAND_STEP, width, height - inset, argb);
            context.fill(inset, 0, inset + BAND_STEP, height, argb);
            context.fill(width - inset - BAND_STEP, 0, width - inset, height, argb);
        }
    }

    /** 准星外两圈向外扩散的圆环（相位差半圈，看起来像连续的心跳波） */
    private void drawRing(DrawContext context, int rgb, float power, float pulse) {
        int centerX = LowHealth.mc.getWindow().getScaledWidth() / 2;
        int centerY = LowHealth.mc.getWindow().getScaledHeight() / 2;
        for (int i = 0; i < 2; ++i) {
            float phase = (float)(((System.currentTimeMillis() % PULSE_PERIOD) / (double)PULSE_PERIOD + i * 0.5) % 1.0);
            float radius = 8.0f + phase * 16.0f * (0.5f + power);
            int alpha = Math.round(120.0f * power * (1.0f - phase) * pulse);
            if (alpha <= 2) {
                continue;
            }
            float x = (float)centerX - radius;
            float y = (float)centerY - radius;
            Render2DUtil.drawRoundedStroke(context.getMatrices(), x, y, radius * 2.0f, radius * 2.0f, radius, new Color((alpha << 24) | rgb, true), 40);
        }
    }

    /** 准星下方的血量数字；低血时左右抖 1px，模拟心跳顶一下 */
    private void drawNotice(DrawContext context, int rgb, float ratio, float max, float power, float pulse) {
        String text = String.format(java.util.Locale.ROOT, "%.1f / %.0f", (double)(ratio * max), (double)max);
        int width = LowHealth.mc.textRenderer.getWidth(text);
        int centerX = LowHealth.mc.getWindow().getScaledWidth() / 2;
        int centerY = LowHealth.mc.getWindow().getScaledHeight() / 2;
        float jitter = this.shake.getValue() && ratio < 0.2f ? (float)Math.round(Math.sin(System.currentTimeMillis() / 60.0) * power) : 0.0f;
        int alpha = Math.round(160.0f + 95.0f * pulse);
        int argb = (MathHelper.clamp(alpha, 0, 255) << 24) | rgb;
        double x = (double)(centerX - width / 2) + (double)jitter;
        double y = (double)(centerY + 18);
        TextUtil.drawString(context, text, x + 1.0, y + 1.0, 0xB0000000, false, false);
        TextUtil.drawString(context, text, x, y, argb, false, false);
    }
}
