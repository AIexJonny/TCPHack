// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\client\BackPackHUD.java
/*
 * 背包显示：在 HUD 上平铺玩家背包（27 格 = 快捷栏之外的 3×9）。
 * 迁移自 AlienV4 (dev.luminous.mod.modules.impl.client.BackPackHUD)，
 * 并按本项目风格重做：主题色 + 圆角，与 ClickGUI/HUD 观感统一。
 *
 * 本轮移除的三项（均为冗余或观感问题）：
 *   - Enable（启用）设置：模块自身的开关（左键）就是启用，再加一层开关没有意义；
 *   - Drawn（显示）设置：本模块本身就是 HUD 元素，再出现在 HUD 模块列表里是多余的；
 *   - Gloss（顶部高光）：高光覆盖面板顶部约 30% 高度，正好压在背包第一行上，
 *     看起来像第一行有一块白色背景，故整体去掉。
 */
package team.tcp.mod.modules.impl.client;

import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.mod.gui.PinkTheme;
import team.tcp.mod.hud.HudElement;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.awt.Color;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;

public class BackPackHUD
extends HudElement {
    public static BackPackHUD INSTANCE;

    /** 网格 3 行 × 9 列 = 背包 27 格 */
    private static final int COLUMNS = 9;
    private static final int ROWS = 3;
    /** 原版 16px 图标居中于 20px 槽位，槽位间保留 2px 留白。 */
    private static final int SLOT_SIZE = 20;
    private static final int SLOT_STEP = 22;
    private static final int ICON_INSET = 2;
    /** 绘制与编辑器共用同一组网格尺寸，不包含可配置内边距。 */
    private static final float PANEL_WIDTH = (COLUMNS - 1) * SLOT_STEP + SLOT_SIZE;
    private static final float PANEL_HEIGHT = (ROWS - 1) * SLOT_STEP + SLOT_SIZE;
    private static final Color CARD_BACKGROUND = new Color(20, 23, 30, 210);
    private static final Color CARD_BORDER = new Color(133, 146, 168, 68);
    private static final Color SLOT_BACKGROUND = new Color(151, 166, 190, 12);

    // 位置按屏幕百分比存：换分辨率不用重调。增量 0.1%（1080p 下约 1.9px）拖动才够准；
    // 旧配置存的是整百分比，加载后同样落在合法值上，配置格式没变。
    private final SliderSetting x = this.add(new SliderSetting("X", 10.0, 0.0, 100.0, 0.1).setChinese("X\u4f4d\u7f6e"));
    private final SliderSetting y = this.add(new SliderSetting("Y", 60.0, 0.0, 100.0, 0.1).setChinese("Y\u4f4d\u7f6e"));
    private final SliderSetting scale = this.add(new SliderSetting("Scale", 1.0, 0.1, 3.0, 0.01).setChinese("\u7f29\u653e"));
    private final BooleanSetting showCount = this.add(new BooleanSetting("ShowCount", true).setChinese("\u663e\u793a\u6570\u91cf"));
    /** 圆角半径：默认取主题值，和 ClickGUI 同步 */
    private final SliderSetting radius = this.add(new SliderSetting("Radius", PinkTheme.RADIUS_PANEL, 0.0, 20.0, 1.0).setChinese("\u5706\u89d2"));
    private final SliderSetting padding = this.add(new SliderSetting("Padding", 3.0, 0.0, 12.0, 1.0).setChinese("\u5185\u8fb9\u8ddd"));
    private final ColorSetting bgColor = this.add(new ColorSetting("Background", CARD_BACKGROUND).setChinese("\u80cc\u666f"));
    private final BooleanSetting border = this.add(new BooleanSetting("Border", true).setChinese("\u63cf\u8fb9"));
    private final ColorSetting borderColor = this.add(new ColorSetting("BorderColor", CARD_BORDER).setChinese("\u63cf\u8fb9\u989c\u8272"));
    /**
     * 整体透明度（0-255）。它是「上限」而不是直接赋值：
     * 拖动滑块只会让面板变淡，不会把某个颜色调得比它自己设定的更不透明，
     * 因此「背景」「描边颜色」里各自调好的 alpha 依然生效。
     */
    private final SliderSetting alpha = this.add(new SliderSetting("Alpha", 210, 0, 255, 1.0).setChinese("\u900f\u660e\u5ea6"));

    public BackPackHUD() {
        super("BackPackHUD", Module.Category.Client);
        this.setChinese("\u80cc\u5305\u663e\u793a");
        INSTANCE = this;
        // 「显示」设置冗余：本模块是 HUD 元素，不应再出现在 HUD 模块列表里。
        // 先从设置列表移除（这样配置文件里的旧值会被忽略），再固定为 false。
        this.getSettings().remove(this.drawn);
        this.drawn.setValueWithoutTask(false);
    }

    // ==================== HUD 编辑器接线 ====================
    // 面板是在 translate(baseX, baseY) 之后从 (-pad, -pad) 开始画的，
    // 所以元素左上角 = 基准点 - 内边距×缩放；moveHud 再做一次反向换算写回百分比。
    @Override
    public float hudX() {
        return this.basePixelX() - this.padding.getValueFloat() * this.scaled();
    }

    @Override
    public float hudY() {
        return this.basePixelY() - this.padding.getValueFloat() * this.scaled();
    }

    @Override
    public void moveHud(float x, float y) {
        float pad = this.padding.getValueFloat() * this.scaled();
        int screenWidth = Math.max(1, mc.getWindow().getScaledWidth());
        int screenHeight = Math.max(1, mc.getWindow().getScaledHeight());
        double percentX = (double)(x + pad) * 100.0 / (double)screenWidth;
        double percentY = (double)(y + pad) * 100.0 / (double)screenHeight;
        this.x.setValue(Math.max(0.0, Math.min(100.0, percentX)));
        this.y.setValue(Math.max(0.0, Math.min(100.0, percentY)));
    }

    @Override
    public float hudScale() {
        return this.scaled();
    }

    @Override
    public boolean hudScalable() {
        return true;
    }

    @Override
    public void setHudScale(float scale) {
        this.scale.setValue(Math.max(0.1, Math.min(3.0, (double)scale)));
    }

    @Override
    public float hudScaleMin() {
        return 0.1f;
    }

    @Override
    public float hudScaleMax() {
        return 3.0f;
    }

    @Override
    public float hudWidth() {
        return (PANEL_WIDTH + 2.0f * this.padding.getValueFloat()) * this.scaled();
    }

    @Override
    public float hudHeight() {
        return (PANEL_HEIGHT + 2.0f * this.padding.getValueFloat()) * this.scaled();
    }

    /** 缩放兜底：0 会让矩阵退化，负值会把面板翻面 */
    private float scaled() {
        float s = this.scale.getValueFloat();
        return s <= 0.001f ? 0.1f : s;
    }

    private float basePixelX() {
        return (float)((double)mc.getWindow().getScaledWidth() * (this.x.getValue() / 100.0));
    }

    private float basePixelY() {
        return (float)((double)mc.getWindow().getScaledHeight() * (this.y.getValue() / 100.0));
    }

    @Override
    public void onRender2D(DrawContext context, float tickDelta) {
        // 不再判断 Enable 设置：ModuleManager 只会对已开启的模块调用 onRender2D，
        // 模块开关（左键）本身就是启用。
        if (Module.nullCheck()) {
            return;
        }
        float s = this.scaled();
        // 位置按屏幕百分比给，换分辨率不用重调
        int screenWidth = mc.getWindow().getScaledWidth();
        int screenHeight = mc.getWindow().getScaledHeight();
        float baseX = (float)((double)screenWidth * (this.x.getValue() / 100.0));
        float baseY = (float)((double)screenHeight * (this.y.getValue() / 100.0));
        ItemStack[] items = this.collectBackpackItems();
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        try {
            matrices.translate(baseX, baseY, 0.0f);
            matrices.scale(s, s, 1.0f);
            this.drawPanel(matrices);
            this.drawSlots(matrices);
            // [性能·第 11 轮] 设置读一次就够，原来放在双层循环里每格读一次
            boolean counts = this.showCount.getValue();
            for (int row = 0; row < ROWS; ++row) {
                for (int col = 0; col < COLUMNS; ++col) {
                    ItemStack stack = items[row * COLUMNS + col];
                    if (stack.isEmpty()) {
                        continue;
                    }
                    int slotX = col * SLOT_STEP + ICON_INSET;
                    int slotY = row * SLOT_STEP + ICON_INSET;
                    Render2DUtil.flushBatch();
                    context.drawItem(stack, slotX, slotY);
                    // 角标（数量 / 耐久条）：原版在「数量 = 1 且没有耐久条」时什么都不画，
                    // 那就别白调这一趟 —— 物品渲染这条路上每次调用都不便宜。
                    if (counts && (stack.getCount() > 1 || stack.isItemBarVisible())) {
                        Render2DUtil.flushBatch();
                        context.drawItemInSlot(mc.textRenderer, stack, slotX, slotY);
                    }
                }
            }
        } finally {
            Render2DUtil.flushBatch();
            matrices.pop();
        }
    }

    /** 低对比槽位底色，不加载纹理，也不覆盖原版物品与耐久条。 */
    private void drawSlots(MatrixStack matrices) {
        int color = limitAlpha(SLOT_BACKGROUND, this.alpha.getValueInt()).getRGB();
        Render2DUtil.beginBatch();
        try {
            for (int row = 0; row < ROWS; row++) {
                for (int col = 0; col < COLUMNS; col++) {
                    Render2DUtil.drawRect(matrices, col * SLOT_STEP, row * SLOT_STEP,
                            SLOT_SIZE, SLOT_SIZE, color);
                }
            }
        } finally {
            Render2DUtil.endBatch();
        }
        Render2DUtil.flushBatch();
    }

    /** 深色卡片与内收描边，保留背景、圆角、透明度及颜色配置。 */
    private void drawPanel(MatrixStack matrices) {
        float pad = this.padding.getValueFloat();
        float panelX = -pad;
        float panelY = -pad;
        float panelW = PANEL_WIDTH + pad * 2.0f;
        float panelH = PANEL_HEIGHT + pad * 2.0f;
        float r = (float)this.radius.getValue();
        int limit = this.alpha.getValueInt();
        team.tcp.api.utils.skia.ScreenSkia.chromeLocal(panelX, panelY, panelW, panelH, r,
                limitAlpha(this.bgColor.getValue(), limit).getRGB());
        if (this.border.getValue()) {
            team.tcp.api.utils.skia.ScreenSkia.outlineLocal(panelX + 0.5f, panelY + 0.5f, panelW - 1.0f, panelH - 1.0f,
                    Math.max(0.0f, r - 0.5f), 1.0f,
                    limitAlpha(this.borderColor.getValue(), limit).getRGB());
        }
    }

    /** 透明度上限：只做变淡，不会让颜色比它自己更不透明 */
    private static Color limitAlpha(Color color, int limit) {
        return ColorUtil.injectAlpha(color, Math.min(color.getAlpha(), limit));
    }

    /**
     * 复用的槽位数组。
     *
     * <p>[性能·第 11 轮] 原实现每帧 new 一个 ItemStack[27] 再填充 —— 纯属白送给 GC。
     * 元素本身是不可变引用，原地覆盖即可。
     */
    private final ItemStack[] cachedItems = new ItemStack[ROWS * COLUMNS];

    /** 取背包 27 格：主背包是槽位 9..35（0..8 是快捷栏） */
    private ItemStack[] collectBackpackItems() {
        if (mc.player == null) {
            for (int i = 0; i < this.cachedItems.length; ++i) {
                this.cachedItems[i] = ItemStack.EMPTY;
            }
            return this.cachedItems;
        }
        for (int i = 0; i < this.cachedItems.length; ++i) {
            this.cachedItems[i] = mc.player.getInventory().getStack(9 + i);
        }
        return this.cachedItems;
    }
}
