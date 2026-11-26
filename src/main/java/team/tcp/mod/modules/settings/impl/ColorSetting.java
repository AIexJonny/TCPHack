// 反编译来源：CFR 0.152
package team.tcp.mod.modules.settings.impl;

import team.tcp.api.utils.math.Timer;
import team.tcp.mod.modules.impl.client.ClickGui;
import team.tcp.mod.modules.settings.Setting;
import java.awt.Color;
import java.util.function.BooleanSupplier;

public class ColorSetting
extends Setting {
    public static final Timer timer = new Timer();
    public static final float effectSpeed = 4.0f;
    private final Color defaultValue;
    public boolean rainbow = false;
    public boolean injectBoolean = false;
    public boolean booleanValue = false;
    private Color value;
    private boolean defaultRainbow = false;
    private boolean defaultBooleanValue = false;
    private boolean allowClientColor = true;
    /** 只为「值为 null」这条日志限一次，避免每帧刷屏 */
    private static boolean warnedNullDefault = false;

    public ColorSetting(String name) {
        this(name, new Color(255, 255, 255));
        this.defaultRainbow = true;
    }

    @Override
    public ColorSetting setChinese(String chinese) {
        super.setChinese(chinese);
        return this;
    }

    public ColorSetting(String name, BooleanSupplier visibilityIn) {
        super(name, visibilityIn);
        this.defaultValue = this.value = new Color(255, 255, 255);
        this.defaultRainbow = true;
    }

    public ColorSetting(String name, Color defaultValue) {
        super(name);
        this.value = defaultValue;
        this.defaultValue = defaultValue;
    }

    public ColorSetting(String name, Color defaultValue, BooleanSupplier visibilityIn) {
        super(name, visibilityIn);
        this.value = defaultValue;
        this.defaultValue = defaultValue;
    }

    public ColorSetting(String name, int defaultValue) {
        this(name, new Color(defaultValue, true));
    }

    public ColorSetting(String name, int defaultValue, BooleanSupplier visibilityIn) {
        this(name, new Color(defaultValue, true), visibilityIn);
    }

    public Color getValue() {
        // [兜底·2026-10-03] 默认值可能是 null（例如传进来的是 PinkTheme.HEADER_GRADIENT，
        // 而蓝白/玻璃主题下它**故意为 null**），此时 value 也是 null，
        // 一路传到渲染层就变成 "Cannot invoke Color.getRed() because ... is null"。
        // 这里兜到默认值、再兜到白色，保证 getValue() 永不返回 null。
        if (this.value == null) {
            this.value = this.defaultValue != null ? this.defaultValue : new Color(255, 255, 255);
            if (!ColorSetting.warnedNullDefault) {
                ColorSetting.warnedNullDefault = true;
                System.out.println("[tcp] ColorSetting \"" + this.getName() + "\" 的值为 null，已回落到 "
                    + (this.defaultValue != null ? "默认值" : "白色") + "（请检查传入的默认色是否为 null）");
            }
        }
        if (this.rainbow) {
            // 客户端级配色：跟随 ClickGUI 的颜色源。
            //
            // 原先这里读的是 ColorsModule.INSTANCE，但该模块从未被 new（INSTANCE 恒 null），
            // 所以这条分支永远走不到，"客户端配色"形同虚设（问题清单 #5 / #21）。
            //
            // 现在改接 ClickGui.getColor()。**只在 ClickGui 处于 Rainbow / Spectrum 模式时接管**：
            // allowClientColor 在大量设置上默认为 true，若无条件接管，即便玩家用的是普通单色主题，
            // 所有彩虹颜色也会被压成同一个静态色 —— 那是比原缺陷更糟的回归。
            ClickGui clickGui = ClickGui.getInstance();
            boolean clientRainbow = clickGui != null
                    && (clickGui.colorMode.getValue() == ClickGui.ColorMode.Rainbow
                        || clickGui.colorMode.getValue() == ClickGui.ColorMode.Spectrum);
            if (this.allowClientColor && clientRainbow) {
                Color client = clickGui.getColor(0.0);
                if (client == null) {
                    // 配色源没准备好时不要用 null 覆盖已有颜色，直接沿用当前值
                    return this.value;
                }
                this.setValue(new Color(client.getRed(), client.getGreen(), client.getBlue(), this.value.getAlpha()));
            } else {
                float[] HSB = Color.RGBtoHSB(this.value.getRed(), this.value.getGreen(), this.value.getBlue(), null);
                float hue = (float)((double)timer.getMs() * 0.36 * (double)effectSpeed / 20.0 % 361.0 / 360.0);
                Color preColor = Color.getHSBColor(hue, HSB[1], HSB[2]);
                this.setValue(new Color(preColor.getRed(), preColor.getGreen(), preColor.getBlue(), this.value.getAlpha()));
            }
        }
        return this.value;
    }

    public void setValue(Color value) {
        this.value = value;
    }

    public void setValue(int value) {
        this.value = new Color(value, true);
    }

    public void setRainbow(boolean rainbow) {
        this.rainbow = rainbow;
    }

    public ColorSetting defaultRainbow(boolean defaultRainbow) {
        this.defaultRainbow = defaultRainbow;
        this.rainbow = defaultRainbow;
        return this;
    }

    public ColorSetting injectBoolean(boolean value) {
        this.injectBoolean = true;
        this.defaultBooleanValue = value;
        this.booleanValue = value;
        return this;
    }

    public ColorSetting allowClientColor(boolean value) {
        this.allowClientColor = value;
        return this;
    }

    public Color getDefaultValue() {
        return this.defaultValue;
    }

    public boolean getDefaultBooleanValue() {
        return this.defaultBooleanValue;
    }

    public boolean getDefaultRainbow() {
        return this.defaultRainbow;
    }
}

