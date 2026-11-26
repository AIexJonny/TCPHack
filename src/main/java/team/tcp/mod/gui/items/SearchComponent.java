// F:\TCPHack\src\main\java\team\tcp\mod\gui\items\SearchComponent.java
package team.tcp.mod.gui.items;

import team.tcp.api.utils.skia.ScreenSkia;

import team.tcp.tcp;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.gui.items.buttons.ModuleButton;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.ClientSetting;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.DrawContext;

/**
 * 搜索列：标题下方是搜索框，搜索框下方是命中的功能行。
 *
 * 交互（全部可用鼠标完成）:
 *  - 点击搜索框任意位置 → 进入输入态，框内出现闪烁光标；
 *  - 点击框右侧 [x] → 清空关键词；
 *  - 框内右侧实时显示命中数量；
 *  - 点击列内其它位置会自动退出输入态，把键盘交还给快捷键。
 *
 * 匹配规则：英文名 / 中文名 / 分类名 三路同时匹配，不受 chinese 语言开关影响。
 * 结果行就是普通 ModuleButton：左键开关、右键展开设置项、Shift+左键重置 与分类列一致。
 */
public class SearchComponent extends Component {

    private static final int BOX_HEIGHT = 14;
    private static final int BOX_GAP = 2;
    private static final int BOX_BOTTOM_GAP = 1;
    /** 清除按钮的点击区宽度 */
    private static final int CLEAR_W = 12;
    private static final int KEY_BACKSPACE = 259;
    private static final int KEY_ENTER = 257;
    private static final int KEY_KP_ENTER = 335;

    private List<ModuleButton> pool;
    private String query;
    private boolean focused = true;

    public SearchComponent(String name, Module.Category category, int x, int y, boolean open) {
        super(name, category, x, y, open);
    }

    @Override
    public void setupItems() {
        // 由 Component 构造器调用，此时子类字段尚未初始化，必须空值保护
        if (this.pool == null) {
            this.pool = new ArrayList<ModuleButton>();
        }
        this.pool.clear();
        for (Module module : tcp.MODULE.getModules()) {
            this.pool.add(new ModuleButton(module));
        }
        this.rebuild();
    }

    @Override
    protected float getHeaderExtraHeight() {
        return (float)(BOX_HEIGHT + BOX_GAP + BOX_BOTTOM_GAP);
    }

    @Override
    protected String getTitle() {
        boolean cn = ClientSetting.INSTANCE == null || ClientSetting.INSTANCE.chinese.getValue();
        return cn ? "\u641c\u7d22" : "Search";
    }

    private void rebuild() {
        String q = this.query == null ? "" : this.query.trim().toLowerCase(Locale.ROOT);
        List<ModuleButton> results = this.getItems();
        results.clear();
        // 空关键词不列出全部功能：原来会把 144 个模块全摊开，列表又长又没信息量。
        // 只有真正输入了关键词才出结果，空的时候由下方显示提示语。
        if (q.isEmpty()) {
            return;
        }
        for (ModuleButton button : this.pool) {
            if (this.matches(button.getModule(), q)) {
                results.add(button);
            }
        }
    }

    private boolean matches(Module module, String q) {
        String english = module.getName();
        if (english != null && english.toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        String chinese = module.getChinese();
        if (chinese != null && chinese.toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        return module.getCategory().name().toLowerCase(Locale.ROOT).contains(q);
    }

    private float boxX() {
        return (float)this.getX() + 2.0f;
    }

    private float boxY() {
        return (float)this.getY() + (float)this.getHeight() - 5.0f + (float)BOX_GAP;
    }

    private float boxW() {
        return (float)this.getWidth() - 4.0f;
    }

    private boolean isInBox(int mouseX, int mouseY) {
        float bx = this.boxX();
        float by = this.boxY();
        return (float)mouseX >= bx && (float)mouseX <= bx + this.boxW()
                && (float)mouseY >= by && (float)mouseY <= by + (float)BOX_HEIGHT;
    }

    /** 是否点在清除按钮上（仅在有关键词时有效） */
    private boolean isInClear(int mouseX, int mouseY) {
        if (this.query == null || this.query.isEmpty()) {
            return false;
        }
        float bx = this.boxX();
        float by = this.boxY();
        float cx = bx + this.boxW() - (float)CLEAR_W;
        return (float)mouseX >= cx && (float)mouseX <= bx + this.boxW()
                && (float)mouseY >= by && (float)mouseY <= by + (float)BOX_HEIGHT;
    }

    @Override
    public void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        // 折叠状态下搜索框不绘制，也不应响应点击
        if (this.isOpen() && this.isInClear(mouseX, mouseY)) {
            this.query = "";
            this.rebuild();
            this.focused = true;
            Item.sound();
            return;
        }
        if (this.isOpen() && this.isInBox(mouseX, mouseY)) {
            // 点击搜索框：进入输入态并吞掉这次点击，避免触发整列拖动
            this.focused = true;
            Item.sound();
            return;
        }
        this.focused = false;
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    public void onKeyTyped(char typedChar, int keyCode) {
        if (!this.focused || !this.isOpen()) {
            super.onKeyTyped(typedChar, keyCode);
            return;
        }
        if (typedChar >= 32 && typedChar != 127) {
            this.query = (this.query == null ? "" : this.query) + typedChar;
            this.rebuild();
        }
    }

    @Override
    public void onKeyPressed(int key) {
        if (!this.focused || !this.isOpen()) {
            super.onKeyPressed(key);
            return;
        }
        if (key == KEY_BACKSPACE) {
            String q = this.query == null ? "" : this.query;
            if (!q.isEmpty()) {
                this.query = q.substring(0, q.length() - 1);
                this.rebuild();
            }
            return;
        }
        if (key == KEY_ENTER || key == KEY_KP_ENTER) {
            this.focused = false;
            return;
        }
        super.onKeyPressed(key);
    }

    @Override
    public void drawScreen(DrawContext context, int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(context, mouseX, mouseY, partialTicks);
        // 折叠时不再绘制搜索框与提示框。原先是无条件绘制，
        // 于是「折叠」后搜索框依旧浮在标题下方，看起来像折叠没生效。
        if (!this.isOpen()) {
            return;
        }
        this.drawSearchBox(context, mouseX, mouseY);
        this.drawEmptyHint(context);
    }

    /**
     * 没有结果时在搜索框下方画一块提示。
     * 因为结果为空时 Component 不会绘制面板体（totalItemHeight 为 0），这里要自己补上，
     * 否则搜索框下面就是一片空白，看不出是「还没输入」还是「搜不到」。
     */
    private void drawEmptyHint(DrawContext context) {
        if (!this.getItems().isEmpty()) {
            return;
        }
        boolean empty = this.query == null || this.query.isEmpty();
        boolean cn = ClientSetting.INSTANCE == null || ClientSetting.INSTANCE.chinese.getValue();
        String hint = empty ? (cn ? "\u8f93\u5165\u5173\u952e\u8bcd\u641c\u7d22" : "Type to search")
                : (cn ? "\u65e0\u5339\u914d\u529f\u80fd" : "No match");
        // 只画一行文字，不再画方框：
        // 方框和上面的搜索框只隔 3px，两个浅色圆角盒子摞在一起会被看成「下拉菜单压在搜索框上」。
        // 同时把间距从 3px 拉到 8px，让两者彻底分开。
        float hx = (float)this.getX() + 5.0f;
        float hy = this.boxY() + (float)BOX_HEIGHT + 8.0f;
        this.drawString(hint, (double)hx, (double)hy, PinkTheme.TEXT_SUB);
    }

    private void drawSearchBox(DrawContext context, int mouseX, int mouseY) {
        float bx = this.boxX();
        float by = this.boxY();
        float bw = this.boxW();
        float bh = (float)BOX_HEIGHT;
        boolean hovered = (float)mouseX >= bx && (float)mouseX <= bx + bw
                && (float)mouseY >= by && (float)mouseY <= by + bh;
        boolean empty = this.query == null || this.query.isEmpty();
        boolean hasText = !empty;

        Color fill = this.focused ? PinkTheme.SETTING_ACCENT_LIGHT : PinkTheme.ROW_IDLE;
        ScreenSkia.chrome(bx, by, bw, bh, PinkTheme.RADIUS_ROW, fill.getRGB());
        ScreenSkia.outline(bx, by, bw, bh, PinkTheme.RADIUS_ROW, 1.0f,
                (this.focused ? PinkTheme.SETTING_ACCENT
                        : ColorUtil.injectAlpha(PinkTheme.BORDER, hovered ? 120 : 60)).getRGB());

        String text = empty ? "搜索 / Search" : this.query;
        Color textColor = empty ? PinkTheme.TEXT_SUB : PinkTheme.TEXT_MAIN;
        float textLeft = bx + 4.0f;
        float textRight = bx + bw - (hasText ? (float)CLEAR_W + 4.0f : 4.0f);
        this.drawString(text, (double)textLeft, (double)(by + (bh - 8.0f) / 2.0f), textColor);

        if (hasText) {
            String count = Integer.toString(this.getItems().size());
            float countX = textRight - (float)this.getStringWidth(count) - 4.0f;
            this.drawString(count, (double)countX, (double)(by + (bh - 8.0f) / 2.0f), PinkTheme.TEXT_SUB);
            float cx = bx + bw - (float)CLEAR_W;
            boolean clearHover = (float)mouseX >= cx && (float)mouseX <= bx + bw
                    && (float)mouseY >= by && (float)mouseY <= by + bh;
            ScreenSkia.chrome(cx + 1.0f, by + 1.0f, (float)CLEAR_W - 2.0f, bh - 2.0f,
                    PinkTheme.RADIUS_ROW, ColorUtil.injectAlpha(clearHover ? PinkTheme.ACCENT : PinkTheme.BORDER, clearHover ? 160 : 80).getRGB());
            this.drawString("x", (double)(cx + 4.0f), (double)(by + (bh - 8.0f) / 2.0f), PinkTheme.TEXT_MAIN);
        }

        if (this.focused) {
            boolean on = System.currentTimeMillis() / 500L % 2L == 0L;
            if (on) {
                String shown = empty ? "" : this.query;
                // 按真实文本宽度定位光标：drawString 会把 x 截断为整数，这里对齐同一基准。
                // 原先用 shown.length() * 4 估算，比例字体下必然错位。
                float caretX = (float)((int)textLeft) + (float)this.getStringWidth(shown) + 1.0f;
                if (caretX > textRight - 2.0f) {
                    caretX = textRight - 2.0f;
                }
                Render2DUtil.drawRect(context.getMatrices(), caretX, by + 2.5f, 1.0f, bh - 5.0f, PinkTheme.TEXT_MAIN.getRGB());
            }
        }
    }
}