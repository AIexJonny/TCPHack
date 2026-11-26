// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.player;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;

public class Replenish
extends Module {
    private final EnumSetting<Mode> mode = this.add(new EnumSetting<Mode>("Mode", Mode.QuickMove));
    private final SliderSetting delay = this.add(new SliderSetting("Delay", 2.0, 0.0, 5.0, 0.01).setSuffix("s"));
    private final SliderSetting min = this.add(new SliderSetting("Min", 50, 1, 100)).setSuffix("%");
    private final SliderSetting forceDelay = this.add(new SliderSetting("ForceDelay", 0.2, 0.0, 4.0, 0.01).setSuffix("s"));
    private final SliderSetting forceMin = this.add(new SliderSetting("ForceMin", 16, 1, 100)).setSuffix("%");
    /**
     * 空位补充：快捷栏那一格被<b>用光</b>（变空）时，自动从背包里拿同一物品续上。
     *
     * <p>对齐 Mio 的 ReplenishModule：它的做法是每 tick 记下每个快捷栏格子"上次是什么"，
     * 一旦这一格空了，就用上一 tick 记下的物品去主背包找一组填进来。
     * 我们原来只处理"还有一点但不满"的情况，格子彻底用空之后就再也补不回来了 ——
     * 而实战里"最后一块方块用完"恰恰是最常见的那一次。
     *
     * <p>记忆只保留"上一 tick"的值（与 Mio 一致）：玩家自己把某格腾空、或主动换手时，
     * 下一 tick 就会忘掉，不会出现"你扔了它又给你塞回来"的黏人行为。
     */
    private final BooleanSetting refillEmpty = this.add(new BooleanSetting("RefillEmpty", true).setChinese("空位补充"));
    private final Timer timer = new Timer();
    /** 每个快捷栏格子上一 tick 放着什么；空了才知道该补什么 */
    private final Item[] lastHotbarItem = new Item[9];

    public Replenish() {
        super("Replenish", Module.Category.Player);
        this.setChinese("\u7269\u54c1\u680f\u8865\u5145");
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (Replenish.mc.player == null || Replenish.mc.world == null) {
            return;
        }
        // [对齐 Mio 的 ReplenishModule] 三道门缺一不可，少一道点出来的就是"错位的点击"：
        //
        // ① 只在「没有界面」或「玩家自己的背包界面」里动手。
        //    其它界面（潜影盒 / 箱子 / 铁砧…）的 syncId 与槽位编号是另一套体系，
        //    而三连 PICKUP 是"照编号点"的，点过去就落到别人的格子里 ——
        //    业主说的「自动补充抽风」「打不开潜影盒」都是这一条。
        //    （Mio 的写法：当前界面是 HandledScreen 且不是 InventoryScreen 就整个不动手。）
        // ② 光标上还捏着东西时绝不点击 —— 这是「补给时镐子会回到背包里」的根因：
        //    三连 PICKUP 的语义完全建立在"第一次点击是空手抓取"之上。光标非空时
        //    第一次点击变成"把手里的放下"，第二次 PICKUP 抓起来的是快捷栏那格
        //    （多半就是镐子），第三次点击再把它放进主背包 —— 镐子就这么"回背包"了。
        // ③ AutoRegear 正在放盒 / 开盒时让路（它自己也在点槽位，两边同时点会把顺序搅乱）。
        if (Replenish.mc.currentScreen != null
                && !(Replenish.mc.currentScreen instanceof net.minecraft.client.gui.screen.ingame.InventoryScreen)) {
            return;
        }
        if (!Replenish.mc.player.currentScreenHandler.getCursorStack().isEmpty()) {
            return;
        }
        if (team.tcp.mod.modules.impl.combat.AutoRegear.INSTANCE.isOn()
            && team.tcp.mod.modules.impl.combat.AutoRegear.isBusy()) {
            return;
        }
        Item[] remember = this.lastHotbarItem;
        for (int i = 0; i < 9; ++i) {
            ItemStack current = Replenish.mc.player.getInventory().getStack(i);
            // 先看"上一 tick 这格是什么"，再看"现在是什么" —— 顺序反过来就永远晚一 tick
            if (this.refillEmpty.getValue() && current.isEmpty()) {
                Item previous = remember[i];
                if (previous != null && previous != Items.AIR && this.refillFromInventory(i, previous)) {
                    this.timer.reset();
                    return;
                }
            }
            if (this.replenish(i)) {
                this.timer.reset();
                return;
            }
            remember[i] = current.getItem();
        }
    }

    /**
     * 把主背包里的 {@code item} 整组搬到<b>空着的</b>快捷栏 {@code hotbarSlot}。
     *
     * <p>[修复·光标残留] 这里原来是「三连 PICKUP」：拿起 → 放下 → 有零头再放回。
     * 服务端一旦在两下之间因为背包变动（吃掉金苹果、扔出水晶）刷新了 revision，
     * 后面那几下会被判为过期而整包 syncState，光标就停在「抓起来没放下」的那一刻，
     * 表现为金苹果 / 水晶跑到鼠标上、只能开背包手动放回去（业主 m03559）。
     * 现在改成单包 SWAP：整组互换，全程不碰光标，服务端要么一次做完要么整包校验失败重同步，
     * 不会留下任何中间态。槽位编号仍只在 playerScreenHandler 下成立（onUpdate 第 ① 道门）。
     */
    private boolean refillFromInventory(int hotbarSlot, Item item) {
        if (!this.timer.passedS(this.delay.getValue())) {
            return false;
        }
        if (!Replenish.mc.player.currentScreenHandler.getCursorStack().isEmpty()) {
            return false;
        }
        int bestSlot = -1;
        int bestCount = 0;
        for (int i = 9; i < 36; ++i) {
            ItemStack candidate = Replenish.mc.player.getInventory().getStack(i);
            if (candidate.isEmpty() || candidate.getItem() != item) continue;
            if (candidate.getCount() <= bestCount) continue;
            bestCount = candidate.getCount();
            bestSlot = i;
        }
        if (bestSlot == -1) {
            return false;
        }
        return InventoryUtil.hotbarSwap(bestSlot, hotbarSlot);
    }

    private boolean replenish(int slot) {
        ItemStack stack = Replenish.mc.player.getInventory().getStack(slot);
        if (stack.isEmpty()) {
            return false;
        }
        if (!stack.isStackable()) {
            return false;
        }
        int percent = (int)((double)stack.getCount() / (double)stack.getMaxCount() * 100.0);
        if ((double)percent > this.min.getValue()) {
            return false;
        }
        // [修复·光标残留] 先挑目标再点：ClickSlot 模式用单包 SWAP，必须挑「背包里更多」的那组，
        // 否则整组互换会把快捷栏那点存货换回背包，越补越少（来回乒乓）。
        boolean swapMode = this.mode.getValue().ordinal() != 0;
        int bestSlot = -1;
        int bestCount = swapMode ? stack.getCount() : 0;
        for (int i = 9; i < 36; ++i) {
            ItemStack item = Replenish.mc.player.getInventory().getStack(i);
            if (item.isEmpty() || !Sorter.canMerge(stack, item)) continue;
            if (!swapMode) {
                bestSlot = i;
                break;
            }
            if (item.getCount() <= bestCount) continue;
            bestCount = item.getCount();
            bestSlot = i;
        }
        if (bestSlot == -1) {
            return false;
        }
        if ((float)percent > this.forceMin.getValueFloat() ? !this.timer.passedS(this.delay.getValue()) : !this.timer.passedS(this.forceDelay.getValue())) {
            return false;
        }
        if (!Replenish.mc.player.currentScreenHandler.getCursorStack().isEmpty()) {
            return false;
        }
        if (swapMode) {
            return InventoryUtil.hotbarSwap(bestSlot, slot);
        }
        // 统一取"当前打开的那个容器"的 syncId。上一步已经保证这里只可能是
        // 玩家自己的 playerScreenHandler(0)，写 currentScreenHandler 是为了让
        // 语义与 Mio / Alien 一致，将来万一放开别的界面也不会点错 handler。
        Replenish.mc.interactionManager.clickSlot(Replenish.mc.player.currentScreenHandler.syncId, bestSlot, 0, SlotActionType.QUICK_MOVE, (PlayerEntity)Replenish.mc.player);
        return true;
    }

    public static enum Mode {
        QuickMove,
        ClickSlot;

    }
}

