// 反编译来源：CFR 0.152
package team.tcp.mod.gui.items.buttons;

import team.tcp.api.utils.math.Animation;
import team.tcp.api.utils.math.Easing;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.gui.ClickGuiScreen;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.modules.impl.client.ClickGui;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import java.awt.Color;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;

public class BooleanButton
extends Button {
    private final BooleanSetting setting;
    private final Animation toggleAnimation = new Animation();

    public BooleanButton(BooleanSetting setting) {
        super(setting.getName());
        this.setting = setting;
        double initial = setting.getValue() ? 1.0 : 0.0;
        this.toggleAnimation.from = initial;
        this.toggleAnimation.to = initial;
    }

    @Override
    public void drawScreen(DrawContext context, int mouseX, int mouseY, float partialTicks) {
        boolean hovered = this.isHovering(mouseX, mouseY);
        double toggleProgress = this.toggleAnimation.get(this.getState() ? 1.0 : 0.0, 160L, Easing.CubicInOut);
        double baseDelay = this.getColorDelay();
        if (ClickGui.getInstance().modern()) {
            this.drawModern(context, hovered, toggleProgress, baseDelay);
            return;
        }
        int accentA = hovered ? ClickGui.getInstance().hoverAlpha.getValueInt() : ClickGui.getInstance().alpha.getValueInt();
        Color unpressedFill = new Color(hovered ? hoverColor : defaultColor, true);
        float w = (float)this.width + 7.0f;
        float h = (float)this.height - 0.5f;
        if (ClickGui.getInstance().colorMode.getValue() == ClickGui.ColorMode.Spectrum) {
            if (toggleProgress >= 0.999) {
                Render2DUtil.drawLutRect(context.getMatrices(), this.x, this.y, w, h, ClickGui.getInstance().getSpectrumLutId(), ClickGui.getInstance().getSpectrumLutHeight(), accentA);
            } else {
                Render2DUtil.rect(context.getMatrices(), this.x, this.y, this.x + w, this.y + h, unpressedFill.getRGB());
                int overlayA = (int)Math.round((double)accentA * toggleProgress);
                if (overlayA > 0) {
                    Render2DUtil.drawLutRect(context.getMatrices(), this.x, this.y, w, h, ClickGui.getInstance().getSpectrumLutId(), ClickGui.getInstance().getSpectrumLutHeight(), overlayA);
                }
            }
        } else {
            Color accent = ClickGui.getInstance().getColor(baseDelay);
            Color pressedFill = new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), accentA);
            Color baseFill = ColorUtil.fadeColor(unpressedFill, pressedFill, toggleProgress);
            Render2DUtil.rect(context.getMatrices(), this.x, this.y, this.x + w, this.y + (float)this.height - 0.5f, baseFill.getRGB());
        }
        float textY = this.getCenteredTextY(this.y, (float)this.height - 0.5f);
        if (hovered && InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
            String resetText = TranslationDict.tr("Reset Default", "\u91cd\u7f6e\u4e3a\u9ed8\u8ba4\u503c");
            // Reset 提示在浅/白行上，用主题强调深色保证可读
            this.drawString(resetText, this.getCenteredTextX(resetText), (double)textY, PinkTheme.SETTING_ACCENT_HOVER.getRGB());
        } else {
            String label = this.setting.getDisplayName();
            this.drawString(label, this.getCenteredTextX(label), (double)textY, this.getState() ? enableTextColor : defaultTextColor);
        }
        if (this.setting.hasParent()) {
            this.drawString(this.setting.isOpen() ? "-" : "+", (double)(this.x + (float)this.width - 1.0f), (double)textY, ClickGui.getInstance().gear.getValue());
        }
    }

    /**
     * 新版控件样式：右侧「ON / OFF 文字 + 开关轨道」。
     *
     * <p>观感要点（2026-10-24 按业主给的参考图重调）：
     * <ul>
     *   <li>关闭且未悬停的行<b>不铺底</b>，只有一行字浮在面板上 —— 参考图里的列表就是这样；</li>
     *   <li>开启行用主题强调色半透明铺底，悬停行用悬停色，两者都不再是"整条实心"；</li>
     *   <li><b>ON / OFF 字样画在轨道内部</b>（圆点的另一侧），开启白字压强调色、关闭白字略微降透明度；</li>
     *   <li>标签过长时按可用宽度省略成 "xx.." ，保证永远压不到开关。</li>
     * </ul>
     */
    private void drawModern(DrawContext context, boolean hovered, double toggleProgress, double baseDelay) {
        float w = (float)this.width + 7.0f;
        float h = (float)this.height - 0.5f;
        boolean on = this.getState();
        Color accent = ClickGui.getInstance().getColor(baseDelay);

        // 行底：只在「开启」或「悬停」时铺，关闭态留空（与 SliderButton / EnumButton 等共用同一套）
        this.drawModernRow(context, hovered, on, baseDelay, this.x, this.y, w, h);

        // 右侧控件：轨道（内含 ON / OFF 字样）+ 圆点
        float trackW = 30.0f;
        float trackH = 11.0f;
        float trackX = this.x + w - trackW - 4.0f;
        float trackY = this.y + (h - trackH) * 0.5f;
        Color trackColor = on ? ColorUtil.injectAlpha(accent, 255) : new Color(255, 255, 255, 56);
        Render2DUtil.drawRoundedRect(context.getMatrices(), trackX, trackY, trackW, trackH, trackH * 0.5f, trackColor);
        // 轨道内一条极淡的上沿高光，和主题里其它控件的质感对齐
        Render2DUtil.drawRoundedRect(context.getMatrices(), trackX + 2.0f, trackY + 0.5f, trackW - 4.0f, 1.0f, 0.5f,
                new Color(255, 255, 255, on ? 70 : 26));

        float knobD = 7.0f;
        float knobPad = (trackH - knobD) * 0.5f;
        float knobX = trackX + 2.0f + (trackW - 4.0f - knobD) * (float)toggleProgress;
        // 圆点先垫一层极淡投影，白点压在浅色轨道上才不"飘"
        Render2DUtil.drawRoundedRect(context.getMatrices(), knobX, trackY + knobPad + 0.5f, knobD, knobD, knobD * 0.5f, new Color(0, 0, 0, 55));
        Render2DUtil.drawRoundedRect(context.getMatrices(), knobX, trackY + knobPad, knobD, knobD, knobD * 0.5f, new Color(255, 255, 255, 255));

        // 状态文字：画在轨道内、圆点的另一侧（开启时圆点在右 → 字样在左；关闭反之）
        String stateText = on ? "ON" : "OFF";
        int stateW = this.getWidth(stateText);
        float stateX = on
                ? trackX + 4.0f
                : Math.max(trackX + 2.0f, trackX + trackW - 4.0f - (float)stateW);
        int stateColor = on ? 0xFFFFFFFF : new Color(255, 255, 255, 190).getRGB();
        float stateY = trackY + (trackH - (float)this.getFontHeight()) * 0.5f;

        float textY = this.getCenteredTextY(this.y, h);
        String label = this.setting.getDisplayName();
        int textColor = on ? enableTextColor : defaultTextColor;
        if (hovered && InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
            label = TranslationDict.tr("Reset Default", "\u91cd\u7f6e\u4e3a\u9ed8\u8ba4\u503c");
            textColor = PinkTheme.SETTING_ACCENT_HOVER.getRGB();
        }
        float labelX = this.x + 6.0f;
        label = this.fit(label, Math.max(10.0f, trackX - 4.0f - labelX));
        this.drawString(label, (double)labelX, (double)textY, textColor);
        this.drawString(stateText, (double)stateX, (double)stateY, stateColor);
        if (this.setting.hasParent() && textColor == defaultTextColor) {
            double markerX = (double)labelX + (double)this.getWidth(label) + 3.0;
            if (markerX + 4.0 < (double)trackX) {
                this.drawString(this.setting.isOpen() ? "-" : "+", markerX, (double)textY, ClickGui.getInstance().gear.getValue());
            }
        }
    }


    @Override
    public void update() {
        this.setHidden(!this.setting.isVisible());
    }

    @Override
    public void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && this.isHovering(mouseX, mouseY) && InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
            if (this.setting.hasParent()) {
                boolean resetChildren = false;
                for (team.tcp.mod.gui.items.Component component : ClickGuiScreen.getInstance().getComponents()) {
                    for (ModuleButton moduleButton : component.getItems()) {
                        if (!moduleButton.getModule().getSettings().contains(this.setting)) continue;
                        moduleButton.resetChildSettingsToDefault(this.setting);
                        resetChildren = true;
                        break;
                    }
                    if (!resetChildren) continue;
                    break;
                }
            }
            this.setting.setValue(this.setting.getDefaultValue());
            BooleanButton.sound();
            return;
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (mouseButton == 1 && this.isHovering(mouseX, mouseY)) {
            BooleanButton.sound();
            this.setting.setOpen(!this.setting.isOpen());
        }
    }

    @Override
    public void toggle() {
        this.setting.setValue(!this.setting.getValue());
    }

    @Override
    public boolean getState() {
        return this.setting.getValue();
    }
}

