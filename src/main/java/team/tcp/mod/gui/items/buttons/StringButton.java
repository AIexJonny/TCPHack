// 反编译来源：CFR 0.152
package team.tcp.mod.gui.items.buttons;

import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.modules.impl.client.ClickGui;
import team.tcp.mod.modules.settings.impl.StringSetting;
import java.awt.Color;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.SelectionManager;
import net.minecraft.util.Formatting;

public class StringButton
extends Button {
    private static final Timer idleTimer = new Timer();
    private static boolean idle;
    private final StringSetting setting;
    public boolean isListening;
    private String currentString = "";

    public StringButton(StringSetting setting) {
        super(setting.getName());
        this.setting = setting;
    }

    public static String removeLastChar(String str) {
        String output = "";
        if (str != null && !str.isEmpty()) {
            output = str.substring(0, str.length() - 1);
        }
        return output;
    }

    public static String getIdleSign() {
        if (idleTimer.passed(500L)) {
            idle = !idle;
            idleTimer.reset();
        }
        if (idle) {
            return "_";
        }
        return "";
    }

    @Override
    public void drawScreen(DrawContext context, int mouseX, int mouseY, float partialTicks) {
        boolean hovered = this.isHovering(mouseX, mouseY);
        double baseDelay = this.getColorDelay();
        float w = (float)this.width + 7.0f;
        float h = (float)this.height - 0.5f;
        boolean modern = ClickGui.getInstance().modern();
        if (modern) {
            // 新版：只有「正在输入」那一行铺强调色，平时不铺底
            this.drawModernRow(context, hovered, this.isListening, baseDelay, this.x, this.y, w, h);
        } else if (ClickGui.getInstance().colorMode.getValue() == ClickGui.ColorMode.Spectrum && this.getState()) {
            int a = !hovered ? ClickGui.getInstance().alpha.getValueInt() : ClickGui.getInstance().hoverAlpha.getValueInt();
            Render2DUtil.drawLutRect(context.getMatrices(), this.x, this.y, w, h, ClickGui.getInstance().getSpectrumLutId(), ClickGui.getInstance().getSpectrumLutHeight(), a);
        } else {
            Color color = ClickGui.getInstance().getColor(baseDelay);
            Render2DUtil.rect(context.getMatrices(), this.x, this.y, this.x + w, this.y + (float)this.height - 0.5f, this.getState() ? (!hovered ? ColorUtil.injectAlpha(color, ClickGui.getInstance().alpha.getValueInt()).getRGB() : ColorUtil.injectAlpha(color, ClickGui.getInstance().hoverAlpha.getValueInt()).getRGB()) : (!hovered ? defaultColor : hoverColor));
        }
        float textY = this.getCenteredTextY(this.y, (float)this.height - 0.5f);
        if (this.isListening) {
            String text = this.currentString + StringButton.getIdleSign();
            // 监听态提示在浅/白行上，用主题强调深色保证可读
            this.drawString(text, this.getCenteredTextX(text), (double)textY, PinkTheme.SETTING_ACCENT_HOVER.getRGB());
        } else if (this.isHovering(mouseX, mouseY) && InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
            String resetText = TranslationDict.tr("Reset Default", "\u91cd\u7f6e\u4e3a\u9ed8\u8ba4\u503c");
            // Reset 提示在白底行上，用主题强调深色保证可读
            this.drawString(resetText, this.getCenteredTextX(resetText), (double)textY, PinkTheme.SETTING_ACCENT_HOVER.getRGB());
        } else if (modern) {
            // 新版：名称左对齐 + 值右对齐
            this.drawModernLabelValue(this.setting.getDisplayName(), this.setting.getValue(), w, h, hovered, defaultTextColor);
        } else {
            String text = this.setting.getDisplayName() + ": " + String.valueOf(Formatting.GRAY) + this.setting.getValue();
            this.drawString(text, this.getCenteredTextX(text), (double)textY, this.getState() ? enableTextColor : defaultTextColor);
        }
    }

    @Override
    public void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && this.isHovering(mouseX, mouseY) && InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
            this.isListening = false;
            this.currentString = "";
            this.setting.setValue(this.setting.getDefaultValue());
            StringButton.sound();
            return;
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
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

    @Override
    public void update() {
        this.setHidden(!this.setting.isVisible());
    }

    private void enterString() {
        if (this.currentString.isEmpty()) {
            this.setting.setValue(this.setting.getDefaultValue());
        } else {
            this.setting.setValue(this.currentString);
        }
        this.onMouseClick();
    }

    @Override
    public void toggle() {
        this.setString(this.setting.getValue());
        this.isListening = !this.isListening;
    }

    @Override
    public boolean getState() {
        return !this.isListening;
    }

    public void setString(String newString) {
        this.currentString = newString;
    }
}

