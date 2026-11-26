// 反编译来源：CFR 0.152
package team.tcp.mod.gui.items.buttons;

import team.tcp.api.utils.skia.ScreenSkia;

import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.gui.ClickGuiScreen;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.gui.items.Component;
import team.tcp.mod.gui.items.Item;
import team.tcp.mod.modules.impl.client.ClickGui;
import java.awt.Color;
import net.minecraft.client.gui.DrawContext;

public class Button
extends Item {
    private boolean state;
    // —— 浅色+粉红 主题默认色（运行时由 ClickGui.updateColor() 覆盖为设置值）——
    /** 行悬停底 = 强调浅底 #FFE3E8 */
    public static int hoverColor = PinkTheme.ACCENT_LIGHT.getRGB();
    /** 行默认底 = 白色 #FFFFFF */
    public static int defaultColor = new Color(255, 255, 255, 236).getRGB();
    /** 未启用文字 = 主深灰 #3D3D3D */
    public static int defaultTextColor = PinkTheme.TEXT_MAIN.getRGB();
    /** 启用文字 = 白色（绘于粉红强调底上） */
    public static int enableTextColor = PinkTheme.HEADER_TEXT.getRGB();
    /** 设置项行悬停底 = 粉蓝浅底 #E3F2FA（与功能项粉红区分，不被 updateColor 覆盖） */
    public static int settingHoverColor = PinkTheme.SETTING_ACCENT_LIGHT.getRGB();
    /** 设置项开启底色 = 粉蓝强调 #8ECAE6（与功能项粉红区分） */
    public static int settingActiveColor = PinkTheme.SETTING_ACCENT.getRGB();

    public Button(String name) {
        super(name);
        this.setHeight(15);
    }

    @Override
    public void drawScreen(DrawContext context, int mouseX, int mouseY, float partialTicks) {
        boolean hovered = this.isHovering(mouseX, mouseY);
        float h = (float)this.height - 0.5f;
        if (this.getState()) {
            int a = hovered ? ClickGui.getInstance().hoverAlpha.getValueInt() : ClickGui.getInstance().alpha.getValueInt();
            double baseDelay = this.getColorDelay();
            if (ClickGui.getInstance().colorMode.getValue() == ClickGui.ColorMode.Spectrum) {
                Render2DUtil.drawLutRect(context.getMatrices(), this.x, this.y, (float)this.width, h, ClickGui.getInstance().getSpectrumLutId(), ClickGui.getInstance().getSpectrumLutHeight(), a);
            } else {
                Color color = PinkTheme.SETTING_ACCENT;   // 设置项开启底 = 粉蓝（与功能项粉红区分）
                ScreenSkia.chrome(this.x, this.y, this.width, h, Math.min(PinkTheme.RADIUS_ROW, h / 2.0f), ColorUtil.injectAlpha(color, a).getRGB());
            }
        } else {
            ScreenSkia.chrome(this.x, this.y, this.width, h, Math.min(PinkTheme.RADIUS_ROW, h / 2.0f), new Color(!hovered ? defaultColor : settingHoverColor, true).getRGB());
        }
        // 主题开启高光时，设置行同样叠一条（与功能行保持一致的质感）。
        // 注：曾试过「左右内缩 + drawRect」省绘制调用，观感变差已回滚。
        if (PinkTheme.glossOn && h > 4.0f && this.width > 8.0f) {
            ScreenSkia.chrome(this.x + 1.0f, this.y + 0.5f, this.width - 2.0f, h * 0.34f, Math.min(PinkTheme.RADIUS_ROW * 0.7f, h * 0.17f), PinkTheme.GLOSS.getRGB());
        }
        float textY = this.getCenteredTextY(this.y, (float)this.height - 0.5f);
        String label = this.getName();
        this.drawString(label, this.getCenteredTextX(label), (double)textY, this.getState() ? enableTextColor : defaultTextColor);
    }

    /**
     * 新版控件样式的「行底」：关闭且未悬停时<b>完全不铺底</b>（参考图里的列表就是文字直接浮在面板上），
     * 开启时铺主题强调色半透明，悬停时铺悬停色。圆角统一 `min(5, h/2)`。
     */
    protected void drawModernRow(DrawContext context, boolean hovered, boolean on, double baseDelay,
                                 float x, float y, float w, float h) {
        float radius = Math.min(5.0f, h * 0.5f);
        if (on) {
            int a = Math.max(70, Math.min(150, ClickGui.getInstance().alpha.getValueInt()));
            Render2DUtil.drawRoundedRect(context.getMatrices(), x, y, w, h, radius,
                    ColorUtil.injectAlpha(ClickGui.getInstance().getColor(baseDelay), a));
        } else if (hovered) {
            Render2DUtil.drawRoundedRect(context.getMatrices(), x, y, w, h, radius,
                    new Color(ColorUtil.injectAlpha(hoverColor, 150), true));
        }
    }

    /** 新版行文字：名称左对齐 + 值右对齐（值用次要文字色，悬停时提亮）。 */
    protected void drawModernLabelValue(String label, String value, float w, float h, boolean hovered, int labelColor) {
        float pad = 6.0f;
        float textY = this.getCenteredTextY(this.y, h);
        int valueColor = hovered ? defaultTextColor : PinkTheme.TEXT_SUB.getRGB();
        int valueW = this.getWidth(value);
        float labelMax = Math.max(10.0f, w - pad * 2.0f - (float)valueW - 4.0f);
        this.drawString(this.fit(label, labelMax), (double)(this.x + pad), (double)textY, labelColor);
        this.drawString(value, (double)(this.x + w - pad - (float)valueW), (double)textY, valueColor);
    }

    /** 按可用宽度把文字裁成 "xxx.."；宽度一律走 {@link #getWidth(String)} 保证与绘制同源。 */
    protected String fit(String text, float maxWidth) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if ((float)this.getWidth(text) <= maxWidth) {
            return text;
        }
        for (int i = text.length() - 1; i > 0; i--) {
            String candidate = text.substring(0, i) + "..";
            if ((float)this.getWidth(candidate) <= maxWidth) {
                return candidate;
            }
        }
        return "";
    }

    @Override
    public void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && this.isHovering(mouseX, mouseY)) {
            this.onMouseClick();
        }
    }

    public void onMouseClick() {
        this.state = !this.state;
        this.toggle();
        Button.sound();
    }

    public void toggle() {
    }

    public boolean getState() {
        return this.state;
    }

    @Override
    public int getHeight() {
        return this.height - 1;
    }

    public boolean isHovering(int mouseX, int mouseY) {
        for (Component component : ClickGuiScreen.getInstance().getComponents()) {
            if (!component.drag) continue;
            return false;
        }
        return (float)mouseX >= this.getX() && (float)mouseX <= this.getX() + (float)this.getWidth() && (float)mouseY >= this.getY() && (float)mouseY <= this.getY() + (float)this.height - 1.0f;
    }
}

