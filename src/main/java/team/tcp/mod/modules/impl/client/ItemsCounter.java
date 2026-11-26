// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.client;

import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.mod.hud.HudElement;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import net.minecraft.block.PistonBlock;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemConvertible;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

public class ItemsCounter
extends HudElement {
    public static ItemsCounter INSTANCE;
    private final BooleanSetting hideEmpty = this.add(new BooleanSetting("HideEmpty", true).setChinese("隐藏空物品"));
    private final BooleanSetting crystal = this.add(new BooleanSetting("Crystal", true).setChinese("末影水晶"));
    private final BooleanSetting xp = this.add(new BooleanSetting("XP", true).setChinese("经验瓶"));
    private final BooleanSetting pearl = this.add(new BooleanSetting("Pearl", true).setChinese("末影珍珠"));
    private final BooleanSetting obsidian = this.add(new BooleanSetting("Obsidian", true).setChinese("黑曜石"));
    private final BooleanSetting egApple = this.add(new BooleanSetting("E-GApple", true).setChinese("金色苹果"));
    private final BooleanSetting gApple = this.add(new BooleanSetting("GApple", true).setChinese("普通金苹果"));
    private final BooleanSetting totem = this.add(new BooleanSetting("Totem", true).setChinese("图腾"));
    private final BooleanSetting web = this.add(new BooleanSetting("Web", true).setChinese("蜘蛛网"));
    private final BooleanSetting anchor = this.add(new BooleanSetting("Anchor", true).setChinese("重生锚"));
    private final BooleanSetting glowstone = this.add(new BooleanSetting("Glowstone", true).setChinese("萤石"));
    private final BooleanSetting piston = this.add(new BooleanSetting("Piston", true).setChinese("活塞"));
    private final BooleanSetting redstone = this.add(new BooleanSetting("RedStone", true).setChinese("红石块"));
    private final BooleanSetting enderChest = this.add(new BooleanSetting("EnderChest", true).setChinese("末影箱"));
    private final BooleanSetting firework = this.add(new BooleanSetting("Firework", true).setChinese("烟花"));
    private final SliderSetting xOffset = this.add(new SliderSetting("X", 100, 0, 1500).setChinese("X坐标"));
    private final SliderSetting yOffset = this.add(new SliderSetting("Y", 100, 0, 1000).setChinese("Y坐标"));
    private final SliderSetting offset = this.add(new SliderSetting("Offset", 18, 0, 30).setChinese("间距"));
    /** 整体缩放：HUD 编辑器右下角手柄拖的就是它 */
    /** 步进 0.01：拖手柄缩放要顺滑，0.1 一格跳得太狠 */
    private final SliderSetting scale = this.add(new SliderSetting("Scale", 1.0, 0.5, 3.0, 0.01).setChinese("缩放"));
    private final ItemStack crystalStack = new ItemStack((ItemConvertible)Items.END_CRYSTAL);
    private final ItemStack xpStack = new ItemStack((ItemConvertible)Items.EXPERIENCE_BOTTLE);
    private final ItemStack pearlStack = new ItemStack((ItemConvertible)Items.ENDER_PEARL);
    private final ItemStack obsidianStack = new ItemStack((ItemConvertible)Items.OBSIDIAN);
    private final ItemStack eGappleStack = new ItemStack((ItemConvertible)Items.ENCHANTED_GOLDEN_APPLE);
    private final ItemStack gappleStack = new ItemStack((ItemConvertible)Items.GOLDEN_APPLE);
    private final ItemStack totemStack = new ItemStack((ItemConvertible)Items.TOTEM_OF_UNDYING);
    private final ItemStack webStack = new ItemStack((ItemConvertible)Items.COBWEB);
    private final ItemStack anchorStack = new ItemStack((ItemConvertible)Items.RESPAWN_ANCHOR);
    private final ItemStack glowstoneStack = new ItemStack((ItemConvertible)Items.GLOWSTONE);
    private final ItemStack pistonStack = new ItemStack((ItemConvertible)Items.PISTON);
    private final ItemStack redstoneStack = new ItemStack((ItemConvertible)Items.REDSTONE_BLOCK);
    private final ItemStack enderChestStack = new ItemStack((ItemConvertible)Items.ENDER_CHEST);
    private final ItemStack fireworkStack = new ItemStack((ItemConvertible)Items.FIREWORK_ROCKET);
    int x;
    int y;
    DrawContext drawContext;

    public ItemsCounter() {
        super("Items", Module.Category.Client);
        this.setChinese("\u7269\u54c1\u6570\u91cf");
        INSTANCE = this;
    }

    // ==================== HUD 编辑器接线 ====================
    // 第一个图标就画在 (xOffset, yOffset)：getItemCount 会先把 x 加上一个间距再返回，
    // 这里读的是同一对设置，所以拖动框与图标位置天然一致。
    @Override
    public float hudX() {
        return this.xOffset.getValueFloat();
    }

    @Override
    public float hudY() {
        return this.yOffset.getValueFloat();
    }

    @Override
    public void moveHud(float x, float y) {
        this.xOffset.setValue(Math.max(this.xOffset.getMin(), Math.min(this.xOffset.getMax(), (double)x)));
        this.yOffset.setValue(Math.max(this.yOffset.getMin(), Math.min(this.yOffset.getMax(), (double)y)));
    }

    /** 每个开启的条目固定占一个间距（隐藏空物品时画的是数量 0 的空栈，x 照样前进） */
    @Override
    public float hudWidth() {
        int count = 0;
        if (this.crystal.getValue()) ++count;
        if (this.xp.getValue()) ++count;
        if (this.pearl.getValue()) ++count;
        if (this.obsidian.getValue()) ++count;
        if (this.egApple.getValue()) ++count;
        if (this.gApple.getValue()) ++count;
        if (this.totem.getValue()) ++count;
        if (this.web.getValue()) ++count;
        if (this.anchor.getValue()) ++count;
        if (this.glowstone.getValue()) ++count;
        if (this.piston.getValue()) ++count;
        if (this.redstone.getValue()) ++count;
        if (this.enderChest.getValue()) ++count;
        if (this.firework.getValue()) ++count;
        if (count <= 0) {
            return 16.0f * this.hudScale();
        }
        return (float)((double)((count - 1) * this.offset.getValueInt() + 16) * (double)this.hudScale());
    }

    @Override
    public float hudHeight() {
        return 16.0f * this.hudScale();
    }

    @Override
    public float hudScale() {
        return this.scale.getValueFloat();
    }

    @Override
    public boolean hudScalable() {
        return true;
    }

    @Override
    public void setHudScale(float scale) {
        this.scale.setValue(Math.max(0.5, Math.min(3.0, (double)scale)));
    }

    @Override
    public void onRender2D(DrawContext drawContext, float tickDelta) {
        int pistonCount;
        this.drawContext = drawContext;
        // 局部坐标从 0 开始画，整体平移到 (xOffset, yOffset) 再按缩放放大 ——
        // 这样物品图标、数量文字、间距会一起缩放，不用逐个换算。
        float scale = this.hudScale();
        this.x = -this.offset.getValueInt();
        this.y = 0;
        drawContext.getMatrices().push();
        drawContext.getMatrices().translate((double)this.xOffset.getValueFloat(), (double)this.yOffset.getValueFloat(), 0.0);
        drawContext.getMatrices().scale(scale, scale, 1.0f);
        if (this.crystal.getValue()) {
            this.crystalStack.setCount(this.getItemCount(Items.END_CRYSTAL));
            this.drawItem(this.crystalStack);
        }
        if (this.xp.getValue()) {
            this.xpStack.setCount(this.getItemCount(Items.EXPERIENCE_BOTTLE));
            this.drawItem(this.xpStack);
        }
        if (this.pearl.getValue()) {
            this.pearlStack.setCount(this.getItemCount(Items.ENDER_PEARL));
            this.drawItem(this.pearlStack);
        }
        if (this.obsidian.getValue()) {
            this.obsidianStack.setCount(this.getItemCount(Items.OBSIDIAN));
            this.drawItem(this.obsidianStack);
        }
        if (this.egApple.getValue()) {
            this.eGappleStack.setCount(this.getItemCount(Items.ENCHANTED_GOLDEN_APPLE));
            this.drawItem(this.eGappleStack);
        }
        if (this.gApple.getValue()) {
            this.gappleStack.setCount(this.getItemCount(Items.GOLDEN_APPLE));
            this.drawItem(this.gappleStack);
        }
        if (this.totem.getValue()) {
            this.totemStack.setCount(this.getItemCount(Items.TOTEM_OF_UNDYING));
            this.drawItem(this.totemStack);
        }
        if (this.web.getValue()) {
            this.webStack.setCount(this.getItemCount(Items.COBWEB));
            this.drawItem(this.webStack);
        }
        if (this.anchor.getValue()) {
            this.anchorStack.setCount(this.getItemCount(Items.RESPAWN_ANCHOR));
            this.drawItem(this.anchorStack);
        }
        if (this.glowstone.getValue()) {
            this.glowstoneStack.setCount(this.getItemCount(Items.GLOWSTONE));
            this.drawItem(this.glowstoneStack);
        }
        if (this.piston.getValue() && ((pistonCount = InventoryUtil.getItemCount(PistonBlock.class)) > 0 || !this.hideEmpty.getValue())) {
            this.x += this.offset.getValueInt();
            this.pistonStack.setCount(Math.max(1, pistonCount));
            this.drawItem(this.pistonStack);
        }
        if (this.redstone.getValue()) {
            this.redstoneStack.setCount(this.getItemCount(Items.REDSTONE_BLOCK));
            this.drawItem(this.redstoneStack);
        }
        if (this.enderChest.getValue()) {
            this.enderChestStack.setCount(this.getItemCount(Items.ENDER_CHEST));
            this.drawItem(this.enderChestStack);
        }
        if (this.firework.getValue()) {
            this.fireworkStack.setCount(this.getItemCount(Items.FIREWORK_ROCKET));
            this.drawItem(this.fireworkStack);
        }
        drawContext.getMatrices().pop();
    }

    private int getItemCount(Item item) {
        int i = InventoryUtil.getItemCount(item);
        if (this.hideEmpty.getValue() && i == 0) {
            return 0;
        }
        this.x += this.offset.getValueInt();
        return Math.max(i, 1);
    }

    private void drawItem(ItemStack itemStack) {
        this.drawContext.drawItem(itemStack, this.x, this.y);
        this.drawContext.drawItemInSlot(ItemsCounter.mc.textRenderer, itemStack, this.x, this.y);
    }
}

