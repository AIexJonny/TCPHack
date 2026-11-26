// 反编译来源：CFR 0.152
package team.tcp.mod.gui.items.buttons;

import team.tcp.api.utils.math.Animation;
import team.tcp.api.utils.math.Easing;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.gui.ClickGuiScreen;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.gui.items.Component;
import team.tcp.mod.modules.impl.client.ClickGui;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.awt.Color;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.SelectionManager;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

public class SliderButton
extends Button {
    private final double min;
    private final double max;
    private final double difference;
    public final SliderSetting setting;
    public boolean isListening;
    private String currentString = "";
    private boolean drag = false;
    private final Animation valueAnimation = new Animation();

    public SliderButton(SliderSetting setting) {
        super(setting.getName());
        this.setting = setting;
        this.min = setting.getMin();
        this.max = setting.getMax();
        this.difference = this.max - this.min;
        double initial = this.partialMultiplier();
        this.valueAnimation.from = initial;
        this.valueAnimation.to = initial;
    }

    @Override
    public void drawScreen(DrawContext context, int mouseX, int mouseY, float partialTicks) {
        this.dragSetting(mouseX, mouseY);
        boolean hovered = this.isHovering(mouseX, mouseY);
        if (ClickGui.getInstance().modern()) {
            this.drawModern(context, hovered, this.valueAnimation.get(this.partialMultiplier(), 200L, Easing.CubicInOut), this.getColorDelay());
            return;
        }
        Render2DUtil.rect(context.getMatrices(), this.x, this.y, this.x + (float)this.width + 7.0f, this.y + (float)this.height - 0.5f, !hovered ? defaultColor : hoverColor);
        double baseDelay = this.getColorDelay();
        double fillProgress = this.valueAnimation.get(this.partialMultiplier(), 200L, Easing.CubicInOut);
        float filledX = (float)((double)this.x + (double)((float)this.width + 7.0f) * fillProgress);
        float h = (float)this.height - 0.5f;
        int a = !hovered ? ClickGui.getInstance().alpha.getValueInt() : ClickGui.getInstance().hoverAlpha.getValueInt();
        if (ClickGui.getInstance().colorMode.getValue() == ClickGui.ColorMode.Spectrum) {
            float fillW = Math.max(0.0f, filledX - this.x);
            Render2DUtil.drawLutRect(context.getMatrices(), this.x, this.y, fillW, h, ClickGui.getInstance().getSpectrumLutId(), ClickGui.getInstance().getSpectrumLutHeight(), a);
        } else {
            Color color = ClickGui.getInstance().getColor(baseDelay);
            Render2DUtil.rect(context.getMatrices(), this.x, this.y, filledX, this.y + (float)this.height - 0.5f, ColorUtil.injectAlpha(color, a).getRGB());
        }
        float textY = this.getCenteredTextY(this.y, (float)this.height - 0.5f);
        if (this.isListening) {
            String text = this.currentString + StringButton.getIdleSign();
            // 滑块监听态提示在浅/白行上，用主题强调深色保证可读
            this.drawString(text, this.getCenteredTextX(text), (double)textY, PinkTheme.SETTING_ACCENT_HOVER.getRGB());
        } else if (hovered && InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
            String resetText = TranslationDict.tr("Reset Default", "\u91cd\u7f6e\u4e3a\u9ed8\u8ba4\u503c");
            // Reset 提示在浅/白行上，用主题强调深色保证可读
            this.drawString(resetText, this.getCenteredTextX(resetText), (double)textY, PinkTheme.SETTING_ACCENT_HOVER.getRGB());
        } else {
            String text = this.setting.getDisplayName() + " " + String.valueOf(Formatting.GRAY) + this.setting.getValueFloat() + this.setting.getSuffix();
            // 滑块行底为浅色，值文字用主深灰保证可读
            this.drawString(text, this.getCenteredTextX(text), (double)textY, defaultTextColor);
        }
    }

    /**
     * 新版控件样式：上行「名称 …… 当前值」、下行一条 1.5px 细线 + 圆环滑块。
     *
     * <p>观感要点（2026-10-24 按业主给的参考图重调）：
     * <ul>
     *   <li>行本身只在悬停时铺一层淡底，平时完全透明，整列看起来"只有文字 + 一条线"；</li>
     *   <li>底轨用白色微透明细线、已填充段用主题强调色，两者都只有 1.5px，不做粗条；</li>
     *   <li>滑块是「强调色外环 + 白色内芯」的圆点，悬停时直径 6 → 7，拖动时手感一致；</li>
     *   <li>圆点中心始终钉在填充末端，两端各留半径余量，0% / 100% 不会越出轨道。</li>
     * </ul>
     */
    private void drawModern(DrawContext context, boolean hovered, double fillProgress, double baseDelay) {
        float w = (float)this.width + 7.0f;
        float h = (float)this.height - 0.5f;
        float radius = Math.min(5.0f, h * 0.5f);
        Color accent = ClickGui.getInstance().getColor(baseDelay);
        if (hovered) {
            Render2DUtil.drawRoundedRect(context.getMatrices(), this.x, this.y, w, h, radius,
                    new Color(ColorUtil.injectAlpha(hoverColor, 150), true));
        }

        float pad = 6.0f;
        float trackH = 1.5f;
        float trackX = this.x + pad;
        float trackW = Math.max(6.0f, w - pad * 2.0f);
        float trackY = this.y + h - 4.0f;
        float filled = Math.max(0.0f, trackW * (float)fillProgress);

        Render2DUtil.drawRoundedRect(context.getMatrices(), trackX, trackY, trackW, trackH, trackH * 0.5f,
                new Color(255, 255, 255, hovered ? 76 : 48));
        if (filled > 0.0f) {
            Render2DUtil.drawRoundedRect(context.getMatrices(), trackX, trackY, filled, trackH, trackH * 0.5f,
                    ColorUtil.injectAlpha(accent, 255));
        }

        float knobD = hovered ? 7.0f : 6.0f;
        float knobX = trackX + filled - knobD * 0.5f;
        knobX = Math.max(trackX - knobD * 0.5f, Math.min(knobX, trackX + trackW - knobD * 0.5f));
        float knobY = trackY + trackH * 0.5f - knobD * 0.5f;
        Render2DUtil.drawRoundedRect(context.getMatrices(), knobX, knobY, knobD, knobD, knobD * 0.5f,
                ColorUtil.injectAlpha(accent, 255));
        float coreD = knobD - 3.0f;
        Render2DUtil.drawRoundedRect(context.getMatrices(), knobX + 1.5f, knobY + 1.5f, coreD, coreD, coreD * 0.5f,
                new Color(255, 255, 255, 255));

        float textY = this.getCenteredTextY(this.y, h) - 2.0f;
        String label = this.setting.getDisplayName();
        String value = this.setting.getValueFloat() + this.setting.getSuffix();
        int textColor = defaultTextColor;
        if (this.isListening) {
            label = this.currentString + StringButton.getIdleSign();
            value = "";
            textColor = PinkTheme.SETTING_ACCENT_HOVER.getRGB();
        } else if (hovered && InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
            label = TranslationDict.tr("Reset Default", "\u91cd\u7f6e\u4e3a\u9ed8\u8ba4\u503c");
            value = "";
            textColor = PinkTheme.SETTING_ACCENT_HOVER.getRGB();
        }
        this.drawString(label, (double)(this.x + pad), (double)textY, textColor);
        if (!value.isEmpty()) {
            double valueX = (double)(this.x + w - pad) - (double)this.getWidth(value);
            int valueColor = hovered ? defaultTextColor : PinkTheme.TEXT_SUB.getRGB();
            this.drawString(value, Math.max((double)(this.x + pad), valueX), (double)textY, valueColor);
        }
    }

    @Override
    public void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && this.isHovering(mouseX, mouseY) && InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
            this.drag = false;
            this.isListening = false;
            this.currentString = "";
            this.setting.setValue(this.setting.getDefaultValue());
            SliderButton.sound();
            return;
        }
        if (this.isHovering(mouseX, mouseY)) {
            SliderButton.sound();
            if (mouseButton == 0) {
                if (this.isListening) {
                    this.toggle();
                } else {
                    this.setSettingFromX(mouseX);
                    this.drag = true;
                }
            } else if (mouseButton == 1) {
                this.toggle();
            }
        }
    }

    @Override
    public boolean isHovering(int mouseX, int mouseY) {
        for (Component component : ClickGuiScreen.getInstance().getComponents()) {
            if (!component.drag) continue;
            return false;
        }
        return (float)mouseX >= this.getX() && (float)mouseX <= this.getX() + (float)this.getWidth() + 8.0f && (float)mouseY >= this.getY() && (float)mouseY <= this.getY() + (float)this.height - 1.0f;
    }

    @Override
    public void update() {
        this.setHidden(!this.setting.isVisible());
    }

    @Override
    public void onKeyTyped(char typedChar, int keyCode) {
        if (this.isListening) {
            this.setString(this.currentString + typedChar);
        }
    }

    @Override
    public void onKeyPressed(int key) {
        if (this.isListening) {
            switch (key) {
                case 256: {
                    this.isListening = false;
                    break;
                }
                case 257: 
                case 335: {
                    this.enterString();
                    break;
                }
                case 86: {
                    if (!InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)341)) break;
                    this.setString(this.currentString + SelectionManager.getClipboard((MinecraftClient)mc));
                    break;
                }
                case 259: {
                    this.setString(StringButton.removeLastChar(this.currentString));
                }
            }
        }
    }

    private void enterString() {
        if (this.currentString.isEmpty() || !this.isNumeric(this.currentString)) {
            this.setting.setValue(this.setting.getDefaultValue());
        } else {
            this.setting.setValue(Double.parseDouble(this.currentString));
        }
        this.onMouseClick();
    }

    public void setString(String newString) {
        this.currentString = newString;
    }

    private void dragSetting(int mouseX, int mouseY) {
        if (this.drag && this.isHovering(mouseX, mouseY) && GLFW.glfwGetMouseButton((long)mc.getWindow().getHandle(), (int)0) == 1) {
            this.setSettingFromX(mouseX);
        } else {
            this.drag = false;
        }
    }

    @Override
    public void toggle() {
        this.setString("" + this.setting.getValueFloat());
        this.isListening = !this.isListening;
    }

    @Override
    public boolean getState() {
        return !this.isListening;
    }

    private void setSettingFromX(int mouseX) {
        double percent = (double)((float)mouseX - this.x) / ((double)this.width + 7.4);
        double result = this.setting.getMin() + this.difference * percent;
        result = Math.max(this.min, Math.min(result, this.max));
        this.setting.setValue(result);
    }

    private double part() {
        return this.setting.getValue() - this.min;
    }

    private double partialMultiplier() {
        return Math.max(0.0, Math.min(this.part() / this.difference, 1.0));
    }

    public void resetFillAnimation() {
        this.valueAnimation.from = 0.0;
        this.valueAnimation.to = 0.0;
    }

    private boolean isNumeric(String str) {
        return str.matches("-?\\d+(\\.\\d+)?");
    }
}

