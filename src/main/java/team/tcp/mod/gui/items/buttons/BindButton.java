// 反编译来源：CFR 0.152
package team.tcp.mod.gui.items.buttons;

import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.modules.impl.client.ClickGui;
import team.tcp.mod.modules.settings.impl.BindSetting;
import java.awt.Color;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Formatting;

public class BindButton
extends Button {
    private final BindSetting setting;
    public boolean isListening;

    public BindButton(BindSetting setting) {
        super(setting.getName());
        this.setting = setting;
    }

    @Override
    public void drawScreen(DrawContext context, int mouseX, int mouseY, float partialTicks) {
        boolean hovered = this.isHovering(mouseX, mouseY);
        double baseDelay = this.getColorDelay();
        float w = (float)this.width + 7.0f;
        float h = (float)this.height - 0.5f;
        boolean modern = ClickGui.getInstance().modern();
        if (modern) {
            // 新版：未绑定的行不铺底，绑定后（getState() 为 false 表示已绑定）铺强调色
            this.drawModernRow(context, hovered, !this.getState(), baseDelay, this.x, this.y, w, h);
        } else if (!this.getState() && ClickGui.getInstance().colorMode.getValue() == ClickGui.ColorMode.Spectrum) {
            int a = !hovered ? ClickGui.getInstance().alpha.getValueInt() : ClickGui.getInstance().hoverAlpha.getValueInt();
            Render2DUtil.drawLutRect(context.getMatrices(), this.x, this.y, w, h, ClickGui.getInstance().getSpectrumLutId(), ClickGui.getInstance().getSpectrumLutHeight(), a);
        } else {
            Color color = ClickGui.getInstance().getColor(baseDelay);
            Render2DUtil.rect(context.getMatrices(), this.x, this.y, this.x + w, this.y + (float)this.height - 0.5f, this.getState() ? (!hovered ? defaultColor : hoverColor) : (!hovered ? ColorUtil.injectAlpha(color, ClickGui.getInstance().alpha.getValueInt()).getRGB() : ColorUtil.injectAlpha(color, ClickGui.getInstance().hoverAlpha.getValueInt()).getRGB()));
        }
        float textY = this.getCenteredTextY(this.y, (float)this.height - 0.5f);
        if (this.isListening) {
            // 原文为 "Press keyCodec Key..."——"keyCodec" 是去混淆工具的替换产物污染了字符串，
            // 已在 #23 第二批修正（这行会直接显示在 GUI 上）
            String listenText = "Press a Key...";
            // 监听提示在浅/白行上，用主题强调深色保证可读
            this.drawString(listenText, this.getCenteredTextX(listenText), (double)textY, PinkTheme.SETTING_ACCENT_HOVER.getRGB());
        } else {
            String str = this.setting.getKeyString();
            if (!this.isListening && this.isHovering(mouseX, mouseY) && InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
                if (this.setting.getName().equals("Key")) {
                    if (this.setting.isHoldEnable()) {
                        String toggleHold = "\u00a77Toggle/\u00a7fHold";
                        // Toggle/Hold、Reset 提示在浅/白行上，用主题强调深色保证可读
                    this.drawString(toggleHold, this.getCenteredTextX(toggleHold), (double)textY, PinkTheme.SETTING_ACCENT_HOVER.getRGB());
                    } else {
                        String toggleHold = "\u00a7fToggle\u00a77/Hold";
                        // Toggle/Hold、Reset 提示在浅/白行上，用主题强调深色保证可读
                    this.drawString(toggleHold, this.getCenteredTextX(toggleHold), (double)textY, PinkTheme.SETTING_ACCENT_HOVER.getRGB());
                    }
                } else {
                    String resetText = TranslationDict.tr("Reset Default", "\u91cd\u7f6e\u4e3a\u9ed8\u8ba4\u503c");
                    this.drawString(resetText, this.getCenteredTextX(resetText), (double)textY, PinkTheme.SETTING_ACCENT_HOVER.getRGB());
                }
            } else if (modern) {
                // 新版：名称左对齐 + 按键值右对齐
                this.drawModernLabelValue(this.setting.getDisplayName(), str, w, h, hovered, defaultTextColor);
            } else {
                String label = this.setting.getDisplayName() + " " + String.valueOf(Formatting.GRAY) + str;
                // 绑键行底为浅色，标签用主深灰保证可读
                this.drawString(label, this.getCenteredTextX(label), (double)textY, defaultTextColor);
            }
        }
    }

    @Override
    public void update() {
        this.setHidden(!this.setting.isVisible());
    }

    @Override
    public void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && this.isHovering(mouseX, mouseY)) {
            if (InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
                if (this.setting.getName().equals("Key")) {
                    this.setting.setHoldEnable(!this.setting.isHoldEnable());
                    BindButton.sound();
                } else {
                    this.setting.setValue(this.setting.getDefaultValue());
                    this.setting.setHoldEnable(false);
                    this.setting.setPressed(false);
                    this.setting.holding = false;
                    BindButton.sound();
                }
            } else {
                this.onMouseClick();
            }
        } else if (this.isListening) {
            this.setting.setValue(-mouseButton - 2);
            this.onMouseClick();
        }
    }

    @Override
    public void onKeyPressed(int key) {
        if (this.isListening) {
            this.setting.setValue(key);
            if (this.setting.getKeyString().equalsIgnoreCase("DELETE")) {
                this.setting.setValue(-1);
            }
            this.onMouseClick();
        }
    }

    @Override
    public void toggle() {
        this.isListening = !this.isListening;
    }

    @Override
    public boolean getState() {
        return !this.isListening;
    }
}

