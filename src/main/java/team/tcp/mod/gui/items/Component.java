// 反编译来源：CFR 0.152
package team.tcp.mod.gui.items;

import team.tcp.api.utils.skia.ScreenSkia;

import team.tcp.api.utils.math.Animation;
import team.tcp.api.utils.math.Easing;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.core.impl.FontManager;
import team.tcp.mod.Mod;
import team.tcp.mod.gui.ClickGuiScreen;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.gui.items.buttons.Button;
import team.tcp.mod.gui.items.buttons.ModuleButton;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.ClickGui;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;

public class Component
extends Mod {
    private final List<ModuleButton> items = new ArrayList<ModuleButton>();
    private final Module.Category category;
    public boolean drag;
    protected DrawContext context;
    private int x;
    private int y;
    private float animX;
    private float animY;
    private float mouseMoveOffsetX;
    private float mouseMoveOffsetY;
    private final Animation xAnimation = new Animation();
    private final Animation yAnimation = new Animation();
    private final Animation openAnimation = new Animation();
    /** 标题栏悬停动画（P1-2 微抬升） */
    private final Animation headerHoverAnimation = new Animation();
    private int x2;
    private int y2;
    private int width;
    private int height;
    private boolean open;
    private boolean hidden = false;

    public Component(String name, Module.Category category, int x, int y, boolean open) {
        super(name);
        this.category = category;
        this.setX(x);
        this.setY(y);
        this.animX = this.x;
        this.animY = this.y;
        if (ClickGui.getInstance() != null) {
            // 生效宽度：窄屏时已按比例收缩（见 ClickGuiScreen.getLayoutScale）
            this.setWidth(ClickGuiScreen.getEffectiveModuleButtonWidth());
            this.setHeight(ClickGui.getInstance().categoryBarHeight.getValueInt() + 5);
        } else {
            this.setWidth(93);
            this.setHeight(18);
        }
        this.open = open;
        this.setupItems();
    }

    public void setupItems() {
    }

    /**
     * 供子类在标题下方预留一段额外高度（例如搜索列的搜索框占位）。
     * 默认 0，普通分类列不受影响。
     */
    protected float getHeaderExtraHeight() {
        return 0.0f;
    }

    private void drag(int mouseX, int mouseY) {
        if (!this.drag) {
            return;
        }
        this.x = this.x2 + mouseX;
        this.y = this.y2 + mouseY;
        this.animX = this.x;
        this.animY = this.y;
    }

    private void updatePosition() {
        if (!ClickGui.getInstance().scrollAnim.getValue() || this.drag) {
            this.animX = this.x;
            this.animY = this.y;
            this.xAnimation.from = this.x;
            this.xAnimation.to = this.x;
            this.yAnimation.from = this.y;
            this.yAnimation.to = this.y;
            return;
        }
        int length = Math.max(1, ClickGui.getInstance().scrollAnimLength.getValueInt());
        Easing easing = ClickGui.getInstance().scrollAnimEasing.getValue();
        this.animX = (float)this.xAnimation.get((double)this.x, (long)length, easing);
        this.animY = (float)this.yAnimation.get((double)this.y, (long)length, easing);
    }

    protected double getColorDelay() {
        return (double)this.getY() / 10.0;
    }

    public void drawScreen(DrawContext context, int mouseX, int mouseY, float partialTicks) {
        this.context = context;
        this.drag(mouseX, mouseY);
        this.updatePosition();
        int x = this.getX();
        int y = this.getY();
        float targetItemHeight = Math.max(0.0f, this.getTotalItemHeight() - 2.0f);
        // P1-3 展开/折叠也走回弹，与开关动画统一（越界值被下面的 clamp 夹住）
        double openProgress = Math.max(0.0, Math.min(1.0, this.openAnimation.get(this.open ? 1.0 : 0.0, 200L, Easing.BackOut)));
        float totalItemHeight = (float)((double)targetItemHeight * openProgress);
        float contentOffsetY = (float)((double)(-targetItemHeight) * (1.0 - openProgress));
        // 标题栏与列按同一比例收缩，否则窄屏下列宽收窄而标题会溢出列外
        int categoryWidth = ClickGuiScreen.getEffectiveCategoryWidth();
        float headerX = (float)x + ((float)this.width - (float)categoryWidth) / 2.0f;
        // P1-2 悬停微抬升：指针压住标题栏时整条上浮 1.5px
        boolean headerHovered = this.isHovering(mouseX, mouseY);
        float hoverAmount = (float)this.headerHoverAnimation.get(headerHovered ? 1.0 : 0.0, 120L, Easing.CubicInOut);
        float headerY = (float)y - hoverAmount * 1.5f;
        float headerW = (float)categoryWidth;
        float headerH = (float)this.height - 5.0f;
        double headerBaseDelay = this.getColorDelay();
        int topAlpha = ClickGui.getInstance().topAlpha.getValueInt();
        // P1-2 抬升时补一条柔和投影，强化「抬起」的暗示
        if (hoverAmount > 0.02f) {
            ScreenSkia.chrome(headerX + 1.5f, (float)y + headerH + 0.5f, headerW - 3.0f, 2.5f,
                    headerH / 2.0f, new Color(80, 60, 75, (int)(70.0f * hoverAmount)).getRGB());
        }
        if (ClickGui.getInstance().colorMode.getValue() == ClickGui.ColorMode.Spectrum) {
            Render2DUtil.drawLutRect(context.getMatrices(), headerX, headerY, headerW, headerH, ClickGui.getInstance().getSpectrumLutId(), ClickGui.getInstance().getSpectrumLutHeight(), topAlpha);
        } else {
            Color topColor = ColorUtil.injectAlpha(ClickGui.getInstance().getColor(headerBaseDelay), topAlpha);
            if (PinkTheme.HEADER_GRADIENT != null) {
                // P0-1 糖果主题：标题栏做水平渐变（主色 → 薄荷），糖果包装感
                ScreenSkia.gradient(headerX, headerY, headerW, headerH, headerH / 2.0f,
                        topColor.getRGB(), ColorUtil.injectAlpha(PinkTheme.HEADER_GRADIENT, topAlpha).getRGB());
            } else {
                ScreenSkia.chrome(headerX, headerY, headerW, headerH, headerH / 2.0f, topColor.getRGB());
            }
        }
        ScreenSkia.outline(headerX, headerY, headerW, headerH, headerH / 2.0f, 1.0f, ColorUtil.injectAlpha(PinkTheme.BORDER, 150).getRGB());
        // 糖果包装感：标题栏顶部叠一条高光（随主题开关）
        if (PinkTheme.glossOn && headerW > 8.0f && headerH > 6.0f) {
            ScreenSkia.chrome(headerX + 2.0f, headerY + 1.0f, headerW - 4.0f, headerH * 0.32f,
                    Math.min(PinkTheme.RADIUS_PANEL, headerH * 0.16f), PinkTheme.GLOSS.getRGB());
        }
        if (openProgress > 0.01) {
            float bodyY = (float)y + (float)this.height - 5.0f + this.getHeaderExtraHeight();
            // 底部留白与顶部/左右统一为 2px，避免最下一行下方出现一块空白
            float bodyH = totalItemHeight + 4.0f;
            // 主题开启投影时，先画一层柔和投影做出浮起感
            if (PinkTheme.shadowOn) {
                ScreenSkia.shadow(x, bodyY, this.width, bodyH, PinkTheme.RADIUS_PANEL);
            }
            if (ClickGui.getInstance().backGround.booleanValue) {
                ScreenSkia.chrome(x, bodyY, this.width, bodyH, PinkTheme.RADIUS_PANEL,
                        ColorUtil.injectAlpha(ClickGui.getInstance().backGround.getValue(), ClickGui.getInstance().backgroundAlpha.getValueInt()).getRGB());
                // 玻璃拟态用白色半透明描边，其余主题用淡粉彩描边（弱化「框」的存在感）
                Color stroke = PinkTheme.glassBorder ? PinkTheme.BORDER : ColorUtil.injectAlpha(PinkTheme.BORDER, 60);
                ScreenSkia.outline(x, bodyY, this.width, bodyH, PinkTheme.RADIUS_PANEL, 1.0f, stroke.getRGB());
            }
            if (ClickGui.getInstance().line.getValue()) {
                float yTop = (float)y + (float)this.height - 5.0f;
                float yBottom = (float)(y + this.height) + totalItemHeight;
                double delayPerPixel = 0.25;
                float leftX = (float)x + 0.2f;
                float rightX = (float)(x + this.width);
                int alpha = ClickGui.getInstance().topAlpha.getValueInt();
                if (ClickGui.getInstance().colorMode.getValue() == ClickGui.ColorMode.Spectrum) {
                    float lineW = 1.0f;
                    Render2DUtil.drawLutRect(context.getMatrices(), leftX, yTop, lineW, yBottom - yTop, ClickGui.getInstance().getSpectrumLutId(), ClickGui.getInstance().getSpectrumLutHeight(), alpha);
                    Render2DUtil.drawLutRect(context.getMatrices(), rightX - lineW, yTop, lineW, yBottom - yTop, ClickGui.getInstance().getSpectrumLutId(), ClickGui.getInstance().getSpectrumLutHeight(), alpha);
                } else {
                    // 合并成一次绘制调用（原先每 2 像素左右各一次 drawLine，一列几百次）
                    final int lineAlpha = alpha;
                    Render2DUtil.drawSideLines(context.getMatrices(), leftX, rightX, yTop, yBottom, 2.0f,
                            yy -> ColorUtil.injectAlpha(ClickGui.getInstance().getColor(yy * delayPerPixel).getRGB(), lineAlpha));
                }
                int bottomColor = ColorUtil.injectAlpha(ClickGui.getInstance().getColor((double)yBottom * delayPerPixel).getRGB(), alpha);
                Render2DUtil.drawLine(context.getMatrices(), x, yBottom, x + this.width, yBottom, bottomColor);
            }
        }
        float barHeight = headerH;
        float iconY = headerY + (barHeight - FontManager.icon.getFontHeight()) / 2.0f;
        String title = this.getTitle();
        float iconW = (float)FontManager.icon.getWidth(this.category.getIcon());
        float titleW = FontManager.isCustomFontEnabled() ? FontManager.ui.getWidth(title) : (float)Component.mc.textRenderer.getWidth(title);
        float titleGap = 4.0f;
        float titleX = headerX + (headerW - (iconW + titleGap + titleW)) / 2.0f;
        FontManager.icon.drawString(context.getMatrices(), this.category.getIcon(), (double)titleX, (double)iconY, Button.enableTextColor);
        float nameFontHeight = FontManager.isCustomFontEnabled() ? FontManager.ui.getFontHeight() : 9.0f;
        float nameY = headerY + (barHeight - nameFontHeight) / 2.0f + (float)ClickGui.getInstance().titleOffset.getValueInt();
        this.drawString(title, (double)(titleX + iconW + titleGap), (double)nameY, Button.enableTextColor);
        if (openProgress > 0.01 && totalItemHeight > 0.5f) {
            int panelX1 = x - 1;
            int panelY1 = (int)((float)y + (float)this.height - 6.0f + this.getHeaderExtraHeight());
            int panelX2 = x + this.width + 1;
            int panelY2 = (int)Math.round((double)(y + this.height) + (double)totalItemHeight + (double)this.getHeaderExtraHeight()) + 1;
            if (panelY2 < panelY1) {
                panelY2 = panelY1;
            }
            Render2DUtil.scissorOn(context, panelX1, panelY1, panelX2, panelY2);
            float yOff = (float)(this.getY() + this.getHeight()) - 3.0f + this.getHeaderExtraHeight() + contentOffsetY;
            // 视口裁剪边界（留 48px 余量）：开合动画期间矩阵带缩放，留余量避免行闪入闪出。
            float viewTop = -48.0f;
            float viewBottom = (float)Component.mc.getWindow().getScaledHeight() + 48.0f;
            for (ModuleButton item : this.getItems()) {
                if (item.isHidden()) continue;
                item.setLocation((float)x + 2.0f, yOff);
                item.setWidth(this.getWidth() - 4);
                float itemBottom = yOff + (float)item.getButtonHeight() + 1.5f + (float)item.itemHeight;
                // 完全在屏幕外的行直接跳过绘制。
                // 它本来会被外层 enableScissor 裁掉，但绘制调用已经发生了 ——
                // 搜索列全命中时 144 行里只有二十来行在屏幕上，其余全在白画。
                if (itemBottom < viewTop || yOff > viewBottom) {
                    yOff = itemBottom;
                    continue;
                }
                if (item.itemHeight > 0.0 || item.subOpen) {
                    int scissorX1 = (int)item.x - 1;
                    int scissorY1 = (int)item.y - 1;
                    int scissorX2 = (int)(item.x + (float)item.getWidth() + 1.0f);
                    int scissorY2 = (int)((double)(yOff + (float)item.getButtonHeight() + 1.5f) + item.itemHeight) + 1;
                    if (scissorY2 < scissorY1) {
                        scissorY2 = scissorY1;
                    }
                    Render2DUtil.scissorOn(context, scissorX1, scissorY1, scissorX2, scissorY2);
                    item.drawScreen(context, mouseX, mouseY, partialTicks);
                    Render2DUtil.scissorOff(context);
                } else {
                    item.drawScreen(context, mouseX, mouseY, partialTicks);
                }
                yOff += (float)item.getButtonHeight() + 1.5f + (float)item.itemHeight;
            }
            Render2DUtil.scissorOff(context);
        }
    }

    public void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && this.isHovering(mouseX, mouseY)) {
            if (ClickGui.getInstance().mouseMove.getValue()) {
                this.setX(this.getX());
                this.setY(this.getY());
                this.animX = this.x;
                this.animY = this.y;
                this.xAnimation.from = this.x;
                this.xAnimation.to = this.x;
                this.yAnimation.from = this.y;
                this.yAnimation.to = this.y;
            }
            this.x2 = this.getX() - mouseX;
            this.y2 = this.getY() - mouseY;
            ClickGuiScreen.getInstance().getComponents().forEach(component -> {
                if (component.drag) {
                    component.drag = false;
                }
            });
            this.drag = true;
            return;
        }
        if (mouseButton == 1 && this.isHovering(mouseX, mouseY)) {
            this.open = !this.open;
            Item.sound();
            return;
        }
        if (!this.open) {
            return;
        }
        this.getItems().forEach(item -> item.mouseClicked(mouseX, mouseY, mouseButton));
    }

    public void mouseReleased(int mouseX, int mouseY, int releaseButton) {
        if (releaseButton == 0) {
            this.drag = false;
        }
        if (!this.open) {
            return;
        }
        this.getItems().forEach(item -> item.mouseReleased(mouseX, mouseY, releaseButton));
    }

    public void onKeyTyped(char typedChar, int keyCode) {
        if (!this.open) {
            return;
        }
        this.getItems().forEach(item -> item.onKeyTyped(typedChar, keyCode));
    }

    public void onKeyPressed(int key) {
        if (!this.open) {
            return;
        }
        this.getItems().forEach(item -> item.onKeyPressed(key));
    }

    public void addButton(ModuleButton button) {
        this.items.add(button);
    }

    public int getX() {
        return (int)(this.animX + this.mouseMoveOffsetX);
    }

    public int getTargetX() {
        return this.x;
    }

    public void setX(int x) {
        this.x = x;
    }

    public int getY() {
        return (int)(this.animY + this.mouseMoveOffsetY);
    }

    public int getTargetY() {
        return this.y;
    }

    public void setY(int y) {
        this.y = y;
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

    public boolean isOpen() {
        return this.open;
    }

    public final List<ModuleButton> getItems() {
        return this.items;
    }

    public void setMouseMoveOffset(float x, float y) {
        this.mouseMoveOffsetX = x;
        this.mouseMoveOffsetY = y;
    }

    private boolean isHovering(int mouseX, int mouseY) {
        // 必须与 drawScreen 用同一个宽度，否则窄屏下标题的点击区会和画出来的对不上
        int categoryWidth = ClickGuiScreen.getEffectiveCategoryWidth();
        int hx = Math.round((float)this.getX() + ((float)this.getWidth() - (float)categoryWidth) / 2.0f);
        int hy = this.getY();
        int hw = categoryWidth;
        int hh = this.getHeight() - 5;
        return mouseX >= hx && mouseX <= hx + hw && mouseY >= hy && mouseY <= hy + hh;
    }

    private float getTotalItemHeight() {
        float height = 0.0f;
        for (ModuleButton item : this.getItems()) {
            item.update();
            double openProgress = item.animation.get(item.subOpen ? 1.0 : 0.0, 200L, Easing.CubicInOut);
            item.itemHeight = item.getVisibleItemHeight() * openProgress;
            height += (float)item.getButtonHeight() + 1.5f + (float)item.itemHeight;
        }
        return height;
    }

    /**
     * 标题栏显示文本。分类列覆盖它做中文本地化，搜索列保持自己的名字。
     * 单独开一个方法而不是改 {@link #getName()}，是为了不动组件用于身份标识的名字。
     */
    protected String getTitle() {
        return this.getName();
    }

    /**
     * 与 {@link #drawString} 使用同一套字体的文本宽度测量。
     *
     * 光标定位、右对齐、居中都必须走这里，不能用「字符数 × 固定宽度」估算：
     * 自定义字体是比例字体，每个字符宽度不同 —— 这正是搜索框光标与文字对不齐的原因。
     */
    protected int getStringWidth(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        if (FontManager.isCustomFontEnabled()) {
            return (int)FontManager.ui.getWidth(text);
        }
        return Component.mc.textRenderer.getWidth(text);
    }

    protected void drawString(String text, double x, double y, Color color) {
        this.drawString(text, x, y, color.hashCode());
    }

    protected void drawString(String text, double x, double y, int color) {
        // [性能] 与原版字体回退分支共用：文字不是纯色批处理的几何，先提交攒下的矩形
        team.tcp.api.utils.render.Render2DUtil.flushBatch();
        // 字阴影由 ClickGui 的 TextShadow 控制（默认关闭），Fonts 模块的 Shadow 仍作总开关
        ClickGui clickGui = ClickGui.getInstance();
        boolean shadow = FontManager.isShadowEnabled() && clickGui != null && clickGui.textShadow.getValue();
        if (FontManager.isCustomFontEnabled()) {
            FontManager.ui.drawString(this.context.getMatrices(), text, (double)((int)x), (double)((int)y), color, shadow);
        } else {
            this.context.drawText(Component.mc.textRenderer, text, (int)x, (int)y, color, shadow);
        }
    }
}

