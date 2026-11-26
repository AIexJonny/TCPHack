// 反编译来源：CFR 0.152
package team.tcp.mod.gui.items.buttons;

import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.gui.ClickGuiScreen;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.modules.impl.client.ClickGui;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import java.awt.Color;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Formatting;

public class EnumButton
extends Button {
    public final EnumSetting<?> setting;
    private boolean open;

    public EnumButton(EnumSetting<?> setting) {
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
            this.drawModernRow(context, hovered, this.getState(), baseDelay, this.x, this.y, w, h);
        } else if (ClickGui.getInstance().colorMode.getValue() == ClickGui.ColorMode.Spectrum && this.getState()) {
            int a = hovered ? ClickGui.getInstance().hoverAlpha.getValueInt() : ClickGui.getInstance().alpha.getValueInt();
            Render2DUtil.drawLutRect(context.getMatrices(), this.x, this.y, w, h, ClickGui.getInstance().getSpectrumLutId(), ClickGui.getInstance().getSpectrumLutHeight(), a);
        } else {
            Color color = ClickGui.getInstance().getColor(baseDelay);
            Render2DUtil.rect(context.getMatrices(), this.x, this.y, this.x + w, this.y + (float)this.height - 0.5f, this.getState() ? (!hovered ? ColorUtil.injectAlpha(color, ClickGui.getInstance().alpha.getValueInt()).getRGB() : ColorUtil.injectAlpha(color, ClickGui.getInstance().hoverAlpha.getValueInt()).getRGB()) : (!hovered ? defaultColor : hoverColor));
        }
        float textY = this.getCenteredTextY(this.y, (float)this.height - 0.5f);
        if (this.isHovering(mouseX, mouseY) && InputUtil.isKeyPressed((long)mc.getWindow().getHandle(), (int)340)) {
            String resetText = this.setting.getName().equalsIgnoreCase("Page") ? TranslationDict.tr("Reset Page", "\u91cd\u7f6e\u9875\u7b7e") : TranslationDict.tr("Reset Default", "\u91cd\u7f6e\u4e3a\u9ed8\u8ba4\u503c");
            // Reset 提示在浅/白行上，用主题强调深色保证可读
            this.drawString(resetText, this.getCenteredTextX(resetText), (double)textY, PinkTheme.SETTING_ACCENT_HOVER.getRGB());
        } else {
            // beta9：枚举值也过词表，否则出现"设置名中文、值英文"的半截状态
            String currentName = ((Enum)this.setting.getValue()).name();
            String valueText = currentName.equalsIgnoreCase("ABC") ? "ABC" : TranslationDict.value(currentName);
            if (modern) {
                // 新版：名称左对齐 + 值右对齐
                this.drawModernLabelValue(this.setting.getDisplayName(), valueText, w, h, hovered,
                        this.getState() ? enableTextColor : defaultTextColor);
            } else {
                String label = this.setting.getDisplayName() + " " + String.valueOf(Formatting.GRAY) + valueText;
                this.drawString(label, this.getCenteredTextX(label), (double)textY, this.getState() ? enableTextColor : defaultTextColor);
            }
        }
        if (this.open) {
            int y = (int)this.y;
            for (Enum e : (Enum[])((Enum)this.setting.getValue()).getDeclaringClass().getEnumConstants()) {
                // 显示的 label 走翻译；选中判定必须用**原始常量名**，否则中文模式下永远匹配不上
                String label = TranslationDict.value(e.name());
                float optionY = this.getCenteredTextY((float)y + (float)this.height + 1.0f, 11.0f);
                // 下拉：选中项用粉红强调，其余用未启用文字色（避免白底上白字）
                this.drawString(label, this.getCenteredTextX(label), (double)optionY, ((Enum)this.setting.getValue()).name().equals(e.name()) ? PinkTheme.SETTING_ACCENT.getRGB() : defaultTextColor);
                y += 11;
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
            if (this.setting.getName().equalsIgnoreCase("Page")) {
                boolean resetPage = false;
                for (team.tcp.mod.gui.items.Component component : ClickGuiScreen.getInstance().getComponents()) {
                    for (ModuleButton moduleButton : component.getItems()) {
                        if (!moduleButton.getModule().getSettings().contains(this.setting)) continue;
                        moduleButton.resetPageSettingsToDefault(this.setting);
                        resetPage = true;
                        break;
                    }
                    if (!resetPage) continue;
                    break;
                }
                EnumButton.sound();
                return;
            }
            Enum defaultValue = (Enum)this.setting.getDefaultValue();
            this.setting.setEnumValue(defaultValue.name());
            EnumButton.sound();
            return;
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (mouseButton == 1 && this.isHovering(mouseX, mouseY)) {
            this.open = !this.open;
            EnumButton.sound();
        } else if (mouseButton == 0 && this.open) {
            int y = (int)this.y;
            for (Enum o : (Enum[])((Enum)this.setting.getValue()).getDeclaringClass().getEnumConstants()) {
                if ((float)mouseX > this.x && (float)mouseX < this.x + (float)this.width && mouseY >= y + this.height + 1 && mouseY < y + this.height + 11 + 1) {
                    this.setting.setEnumValue(String.valueOf(o));
                    EnumButton.sound();
                }
                y += 11;
            }
        }
    }

    @Override
    public int getHeight() {
        return super.getHeight() + (this.open ? 11 * ((Enum[])((Enum)this.setting.getValue()).getDeclaringClass().getEnumConstants()).length : 0);
    }

    @Override
    public void toggle() {
        this.setting.increaseEnum();
    }

    @Override
    public boolean getState() {
        return true;
    }
}

