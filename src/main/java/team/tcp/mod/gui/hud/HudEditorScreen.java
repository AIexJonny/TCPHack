// F:/TCPHack/src/main/java/team/tcp/mod/gui/hud/HudEditorScreen.java
package team.tcp.mod.gui.hud;

import net.minecraft.client.gui.DrawContext;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.api.utils.render.TextUtil;
import team.tcp.api.utils.Wrapper;
import team.tcp.mod.gui.ClickGuiScreen;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.gui.items.Component;
import team.tcp.api.utils.render.GlassUI;
import team.tcp.api.utils.skia.Skia;
import team.tcp.mod.gui.items.buttons.ModuleButton;
import team.tcp.mod.hud.HudElement;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.EnterHud;

import java.awt.Color;

/**
 * HUD 编辑界面：只有一列 HUD 元素列表 + 一层可拖动的手柄。
 *
 * <p>继承 {@link ClickGuiScreen}，所以下面这些全都直接复用、零重复代码：
 * 面板拖动/吸附、展开与悬停动画、滑条/枚举/颜色/按键设置项、搜索列以外的列布局、
 * 键盘与滚轮处理、主题配色。
 *
 * <p>多出来的一层是：在 HUD 元素的**真实屏幕位置**画一个虚线框和手柄，
 * 按住手柄拖动即可改位置 —— 写回元素自己的 X/Y 设置，配置格式不变。
 */
public class HudEditorScreen extends ClickGuiScreen {

    private static HudEditorScreen instance;

    /** 正在拖动的元素（null = 没在拖） */
    private HudElement dragging;
    private float dragOffsetX;
    private float dragOffsetY;

    /** 正在缩放的元素（null = 没在缩放） */
    private HudElement resizing;
    private float resizeStartScale;
    private float resizeStartWidth;
    /** 按下缩放手柄时的鼠标坐标：缩放按“鼠标移动了多少像素”换算，不按元素当前左边换算 */
    private float resizeStartMouseX;
    /** 吸附阈值（逻辑像素）：离屏幕边或其他元素边这么近就自动对齐 */
    private static final float SNAP_THRESHOLD = 6.0f;

    public static HudEditorScreen getInstance() {
        if (instance == null) {
            instance = new HudEditorScreen();
        }
        return instance;
    }

    /**
     * Esc 关闭界面时，把 EnterHud 模块一起关掉。
     *
     * <p>否则会出现「界面关了但模块还开着」：此后任何原因触发一次 onEnable 就又弹回来，
     * 表现成"关不掉的界面"（历史 bug）。另一半在 {@code EnterHud.onDisable()}：
     * 模块被关掉时负责把界面收走 —— 两边对称，快捷键按一下开、再按一下关。
     */
    @Override
    public void close() {
        super.close();
        if (EnterHud.INSTANCE != null && EnterHud.INSTANCE.isOn()) {
            EnterHud.INSTANCE.setState(false);
        }
    }

    public HudEditorScreen() {
        super();
        // 父类构造函数会把全部分类列都建出来，这里清掉换成我们自己的单列
        this.components.clear();
        int screenWidth = Wrapper.mc.getWindow().getScaledWidth();
        int screenHeight = Wrapper.mc.getWindow().getScaledHeight();
        int buttonWidth = ClickGuiScreen.getEffectiveModuleButtonWidth();
        int startX = Math.round(((float)screenWidth - (float)buttonWidth) / 2.0f);
        int startY = Math.round((float)screenHeight / 6.0f);
        Component panel = new Component("HUD", Module.Category.Client, startX, startY, true) {
            @Override
            public void setupItems() {
                for (HudElement element : HudElement.elements()) {
                    this.addButton(new ModuleButton(element));
                }
            }

            @Override
            protected String getTitle() {
                return "HUD";
            }
        };
        this.components.add(panel);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        this.renderDragHandles(context, mouseX, mouseY);
        this.renderHint(context, mouseX, mouseY);
    }

    /**
     * 底部操作提示。只在没有元素被拖动时显示，免得拖到屏幕底部被它挡住视线。
     */
    private void renderHint(DrawContext context, int mouseX, int mouseY) {
        if (this.dragging != null) {
            return;
        }
        String hint = "左键拖框移动 · 拖右下角小方块缩放 · 列表里可开关与调设置 · Esc 退出";
        int width = Wrapper.mc.textRenderer.getWidth(hint);
        int screenWidth = Wrapper.mc.getWindow().getScaledWidth();
        int screenHeight = Wrapper.mc.getWindow().getScaledHeight();
        TextUtil.drawString(context, hint, (double)((screenWidth - width) / 2), (double)(screenHeight - 14), new Color(255, 255, 255, 110).getRGB(), false, false);
    }

    /** 在每个 HUD 元素的位置上画框 + 手柄；鼠标按住手柄即开始拖动 */
    private void renderDragHandles(DrawContext context, int mouseX, int mouseY) {
        for (HudElement element : HudElement.elements()) {
            if (!element.hudEditorVisible()) {
                continue;
            }
            float x = element.hudX();
            float y = element.hudY();
            // 框必须和内容**同尺寸**：以前这里把宽度夹到最小 48、再按 x-2/w+4 外扩 2px，
            // 结果窄元素（尤其列表）的框总比卡片大一圈，看着就是"框贴边了、字没贴边"。
            float w = Math.max(1.0f, element.hudWidth());
            float h = Math.max(1.0f, element.hudHeight());
            boolean hovered = (float)mouseX >= x - 3.0f && (float)mouseX <= x + w + 3.0f
                    && (float)mouseY >= y - 3.0f && (float)mouseY <= y + h + 3.0f;
            boolean active = this.dragging == element;
            int box = active ? PinkTheme.ACCENT.getRGB() : (hovered ? PinkTheme.SETTING_ACCENT.getRGB() : new Color(255, 255, 255, 70).getRGB());
            Render2DUtil.drawRoundedStroke(context.getMatrices(), x, y, w, h, 3.0f, new Color(box, true), 4);
            // 右下角手柄 = 缩放手柄（原来的左上角小方块已去掉：整块框都能拖动，留着那个点只会让人以为它才是拖拽点）。
            // 只给「支持缩放」的元素画 —— 文字型 HUD 还没接字号，画了会骗人。

            if (element.hudScalable()) {
                float hx = x + w - 4.0f;
                float hy = y + h - 4.0f;
                boolean handleHovered = (float)mouseX >= hx - 2.0f && (float)mouseX <= hx + 10.0f
                        && (float)mouseY >= hy - 2.0f && (float)mouseY <= hy + 10.0f;
                int handleColor = this.resizing == element ? PinkTheme.ACCENT.getRGB()
                        : (handleHovered ? PinkTheme.SETTING_ACCENT.getRGB() : PinkTheme.SETTING_ACCENT_LIGHT.getRGB());
                Render2DUtil.drawRoundedRect(context.getMatrices(), hx, hy, 8.0f, 8.0f, 2.0f, new Color(handleColor, true), 4);
                // 两条斜线：国际通用的「可拉伸」记号
                for (int i = 0; i < 2; ++i) {
                    Render2DUtil.drawRect(context.getMatrices(), hx + 2.0f + (float)i * 3.0f, hy + 2.0f, 1.0f, 4.0f, new Color(40, 40, 46, 200).getRGB());
                }
            }
            // 元素名：贴在框的上沿（上面没空间就画进框内），带一层暗底保证任何背景上都读得清
            String name = element.getDisplayName();
            int nameWidth = Wrapper.mc.textRenderer.getWidth(name);
            float labelY = y - 13.0f;
            if (labelY < 1.0f) {
                labelY = y + 1.0f;
            }
            context.fill((int)x - 4, (int)labelY - 1, (int)(x + (float)nameWidth) + 2, (int)labelY + 9, 0x99000000);
            TextUtil.drawString(context, name, (double)(x - 2.0f), (double)labelY, active ? PinkTheme.ACCENT.getRGB() : new Color(235, 235, 245, 220).getRGB(), false, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // 先判缩放手柄：它压在框的右下角，命中就进缩放，不进拖动
        if (button == 0) {
            for (HudElement element : HudElement.elements()) {
                if (!element.hudEditorVisible() || !element.hudScalable()) {
                    continue;
                }
                float w = Math.max(48.0f, element.hudWidth());
                float h = Math.max(12.0f, element.hudHeight());
                float hx = element.hudX() + w - 4.0f;
                float hy = element.hudY() + h - 4.0f;
                if (mouseX >= (double)(hx - 2.0f) && mouseX <= (double)(hx + 10.0f)
                        && mouseY >= (double)(hy - 2.0f) && mouseY <= (double)(hy + 10.0f)) {
                    this.resizing = element;
                    this.resizeStartScale = element.hudScale();
                    this.resizeStartWidth = w;
                    this.resizeStartMouseX = (float)mouseX;
                    return true;
                }
            }
        }
        if (button == 0) {
            for (HudElement element : HudElement.elements()) {
                if (!element.hudEditorVisible()) {
                    continue;
                }
                float x = element.hudX();
                float y = element.hudY();
                float w = Math.max(48.0f, element.hudWidth());
                float h = Math.max(12.0f, element.hudHeight());
                if (mouseX >= x - 6.0 && mouseX <= x + w + 2.0 && mouseY >= y - 6.0 && mouseY <= y + h + 2.0) {
                    this.dragging = element;
                    this.dragOffsetX = (float)mouseX - x;
                    this.dragOffsetY = (float)mouseY - y;
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (this.resizing != null && button == 0) {
            // 按「鼠标相对按下点移动了多少像素」换算缩放。
            // 旧写法用 element.hudX() 当锚点，而背包显示这类元素的 hudX 会随缩放一起往左移，
            // 于是「鼠标不动 → 宽度变小 → 锚点左移 → 再算更大」形成正反馈，一拉就 1 跳到 2。
            // 锚点改成按下瞬间的鼠标坐标后，完全是开环映射，拖多少算多少。
            float reference = Math.max(48.0f, this.resizeStartWidth);
            float delta = (float)mouseX - this.resizeStartMouseX;
            float target = this.resizeStartScale * (reference + delta) / reference;
            target = Math.round(target * 100.0f) / 100.0f;
            target = Math.max(this.resizing.hudScaleMin(), Math.min(this.resizing.hudScaleMax(), target));
            this.resizing.setHudScale(target);
            return true;
        }
        if (this.dragging != null && button == 0) {
            float w = Math.max(48.0f, this.dragging.hudWidth());
            float h = Math.max(12.0f, this.dragging.hudHeight());
            float nx = (float)mouseX - this.dragOffsetX;
            float ny = (float)mouseY - this.dragOffsetY;
            float snap = this.dragging.hudSnap();
            if (snap > 0.0f) {
                nx = Math.round(nx / snap) * snap;
                ny = Math.round(ny / snap) * snap;
            }
            nx = this.snapAxis(nx, w, true, this.dragging);
            ny = this.snapAxis(ny, h, false, this.dragging);
            this.dragging.moveHud(nx, ny);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    /**
     * 边缘吸附：先吸屏幕四边（贴边不留缝），再吸其他 HUD 元素的四条边（彼此对齐）。
     *
     * <p>只看 6 像素以内，超出就原样返回 —— 吸附是用来对齐，不是用来抢鼠标。
     *
     * @param pos   当前坐标（左或上）
     * @param size  元素尺寸（宽或高）
     * @param horizontal true = 算 X 轴，false = 算 Y 轴
     * @param self  正在拖的元素，跳过它自己
     */
    private float snapAxis(float pos, float size, boolean horizontal, HudElement self) {
        float limit = horizontal ? (float)Wrapper.mc.getWindow().getScaledWidth()
                : (float)Wrapper.mc.getWindow().getScaledHeight();
        if (pos <= SNAP_THRESHOLD) {
            return 0.0f;
        }
        if (pos + size >= limit - SNAP_THRESHOLD) {
            return limit - size;
        }
        for (HudElement other : HudElement.elements()) {
            if (other == self || !other.hudEditorVisible()) {
                continue;
            }
            float otherPos = horizontal ? other.hudX() : other.hudY();
            float otherSize = horizontal ? Math.max(48.0f, other.hudWidth()) : Math.max(12.0f, other.hudHeight());
            if (Math.abs(pos - otherPos) <= SNAP_THRESHOLD) {
                return otherPos;
            }
            if (Math.abs(pos + size - (otherPos + otherSize)) <= SNAP_THRESHOLD) {
                return otherPos + otherSize - size;
            }
            if (Math.abs(pos - (otherPos + otherSize)) <= SNAP_THRESHOLD) {
                return otherPos + otherSize;
            }
            if (Math.abs(pos + size - otherPos) <= SNAP_THRESHOLD) {
                return otherPos - size;
            }
        }
        return pos;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.resizing != null && button == 0) {
            this.resizing = null;
            return true;
        }
        if (this.dragging != null && button == 0) {
            this.dragging = null;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }
}
