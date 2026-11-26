// 反编译来源：CFR 0.152
package team.tcp.mod.gui.items;

import team.tcp.api.utils.math.Animation;
import team.tcp.api.utils.math.Easing;
import team.tcp.core.impl.FontManager;
import team.tcp.mod.Mod;
import team.tcp.mod.modules.impl.client.ClickGui;
import java.awt.Color;
import java.util.Objects;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.sound.SoundEvents;

public class Item
extends Mod {
    public static DrawContext context;
    protected float x;
    protected float y;
    protected int width;
    protected int height;
    private boolean hidden;
    private final Animation visibleHeightAnimation = new Animation();

    public Item(String name) {
        super(name);
    }

    public void setLocation(float x, float y) {
        this.x = x;
        this.y = y;
    }

    public static void sound() {
        if (ClickGui.getInstance().sound.getValue()) {
            mc.getSoundManager().play((SoundInstance)PositionedSoundInstance.master((RegistryEntry)SoundEvents.UI_BUTTON_CLICK, (float)ClickGui.getInstance().soundPitch.getValueFloat()));
        }
    }

    public void drawScreen(DrawContext context, int mouseX, int mouseY, float partialTicks) {
    }

    public void mouseClicked(int mouseX, int mouseY, int mouseButton) {
    }

    public void mouseReleased(int mouseX, int mouseY, int releaseButton) {
    }

    public void update() {
    }

    public void onKeyTyped(char typedChar, int keyCode) {
    }

    public void onKeyPressed(int key) {
    }

    public float getX() {
        return this.x;
    }

    public float getY() {
        return this.y;
    }

    public int getWidth() {
        return this.width;
    }

    public void setWidth(int width) {
        this.width = width;
    }

    public int getHeight() {
        return this.height;
    }

    public void setHeight(int height) {
        this.height = height;
    }

    public boolean isHidden() {
        return this.hidden;
    }

    public void setHidden(boolean hidden) {
        this.hidden = hidden;
    }

    public double getVisibleHeight() {
        double target = this.hidden ? 0.0 : (double)this.getHeight();
        return this.visibleHeightAnimation.get(target, 200L, Easing.CubicInOut);
    }

    protected double getColorDelay() {
        return (double)this.y / 10.0;
    }

    protected void drawString(String text, double x, double y, Color color) {
        this.drawString(text, x, y, color.hashCode());
    }

    protected void drawString(String text, double x, double y, int color) {
        // [性能] 文字是带贴图的绘制，不走 Render2DUtil 的纯色批处理。
        // 必须先提交攒下的矩形，否则它们会在文字之后才落到屏幕上，把字盖住。
        team.tcp.api.utils.render.Render2DUtil.flushBatch();
        // 同 Component.drawString：界面字阴影由 ClickGui 的 TextShadow 控制，默认关闭
        ClickGui clickGui = ClickGui.getInstance();
        boolean shadow = FontManager.isShadowEnabled() && clickGui != null && clickGui.textShadow.getValue();
        if (FontManager.isCustomFontEnabled()) {
            FontManager.ui.drawString(context.getMatrices(), text, (double)((int)x), (double)((int)y), color, shadow);
        } else {
            context.drawText(Item.mc.textRenderer, text, (int)x, (int)y, color, shadow);
        }
    }

    protected int getFontHeight() {
        if (FontManager.isCustomFontEnabled()) {
            return (int)FontManager.ui.getFontHeight();
        }
        Objects.requireNonNull(Item.mc.textRenderer);
        return 9;
    }

    protected float getCenteredTextY(float baseY, float boxHeight) {
        return baseY + (boxHeight - (float)this.getFontHeight()) / 2.0f + (float)ClickGui.getInstance().textOffset.getValueInt();
    }

    protected double getCenteredTextX(String text) {
        return (double)this.x + ((double)this.width - (double)this.getWidth(text)) / 2.0;
    }

    protected int getWidth(String s) {
        if (FontManager.isCustomFontEnabled()) {
            return (int)FontManager.ui.getWidth(s);
        }
        return Item.mc.textRenderer.getWidth(s);
    }
}

