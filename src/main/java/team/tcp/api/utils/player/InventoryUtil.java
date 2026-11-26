// 反编译来源：CFR 0.152
package team.tcp.api.utils.player;

import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.core.impl.CommandManager;
import team.tcp.mod.modules.impl.client.AntiCheat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.world.World;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PickFromInventoryC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;

public class InventoryUtil
implements Wrapper {
    static int lastSlot = -1;
    static int lastSelect = -1;

    /** PickFromInventory 生效性判定：0=未探测 1=可用 2=本服不认（禁用该通路） */
    private static final int PICK_SWAP_UNKNOWN = 0;
    private static final int PICK_SWAP_WORKING = 1;
    private static final int PICK_SWAP_BROKEN = 2;
    /** 判定超时（毫秒）：超过这段时间目标槽还没换成目标物品，就认定服务端忽略了发包 */
    private static final long PICK_SWAP_TIMEOUT_MS = 400L;
    private static volatile int pickSwapState = PICK_SWAP_UNKNOWN;
    private static final List<PickSwapProbe> pickSwapProbes = new CopyOnWriteArrayList<PickSwapProbe>();
    private static World pickSwapWorld;
    private static boolean pickSwapWarned;

    private static final class PickSwapProbe {
        final int containerSlot;
        final int selectedSlot;
        final Item expectedItem;
        final long sentAt;

        PickSwapProbe(int containerSlot, int selectedSlot, Item expectedItem) {
            this.containerSlot = containerSlot;
            this.selectedSlot = selectedSlot;
            this.expectedItem = expectedItem;
            this.sentAt = System.currentTimeMillis();
        }
    }

    public static void inventorySwap(int slot, int selectedSlot) {
        if (slot == lastSlot) {
            InventoryUtil.switchToSlot(lastSelect);
            lastSlot = -1;
            lastSelect = -1;
            return;
        }
        if (slot - 36 == selectedSlot) {
            return;
        }
        if (!EntityUtil.inInventory()) {
            return;
        }
        // [修复·背包鬼手] PickFromInventory 是"请求型"发包，服务端不认就静默失败，
        // 表现为背包里的珍珠/水晶/潜影盒/药水全都用不出来（放到快捷栏就正常）。
        // pickSwapState 由 InventorySwapWatchdog 探测：一旦确认没生效，本次会话整体退回 ClickSlot 正规交换。
        if (AntiCheat.INSTANCE.invSwapBypass.getValue() && pickSwapState != PICK_SWAP_BROKEN) {
            if (slot - 36 >= 0) {
                lastSlot = slot;
                lastSelect = selectedSlot;
                InventoryUtil.switchToSlot(slot - 36);
                return;
            }
            InventoryUtil.trackPickSwap(slot, selectedSlot);
            mc.getNetworkHandler().sendPacket((Packet)new PickFromInventoryC2SPacket(slot));
            return;
        }
        InventoryUtil.clickSwap(slot, selectedSlot);
    }

    /** 正规交换通路：ClickSlot(SWAP) 所有服务端都认，代价是反作弊能看到一次快捷栏交换 */
    private static void clickSwap(int slot, int selectedSlot) {
        if (InventoryUtil.mc.player == null || InventoryUtil.mc.player.currentScreenHandler == null) {
            return;
        }
        InventoryUtil.mc.interactionManager.clickSlot(InventoryUtil.mc.player.currentScreenHandler.syncId, slot, selectedSlot, SlotActionType.SWAP, (PlayerEntity)InventoryUtil.mc.player);
        InventoryUtil.mc.player.getInventory().updateItems();
    }

    /**
     * 单包 SWAP：把背包槽 {@code slot} 与快捷栏槽 {@code hotbarSlot}（0..8）整组互换。
     *
     * <p>补货用它替代原来的「三连 PICKUP」：SWAP 全程不碰光标，服务端一次结算完，
     * 中间不存在「第一下抓到光标上、第二下被服务端丢包」的窗口 —— 业主 m03559 的
     * 「金苹果 / 水晶跑到鼠标上，得开背包手动放回去」就是三连 PICKUP 掉包留下的光标残留。
     *
     * <p>注意：SWAP 是<b>整组交换</b>而不是合并，调用方必须先确认「背包那组更多」，
     * 否则反向交换会把快捷栏越补越少。
     */
    public static boolean hotbarSwap(int slot, int hotbarSlot) {
        PlayerEntity player = InventoryUtil.mc.player;
        if (player == null || player.currentScreenHandler == null) {
            return false;
        }
        if (slot < 0 || hotbarSlot < 0 || hotbarSlot > 8) {
            return false;
        }
        InventoryUtil.mc.interactionManager.clickSlot(player.currentScreenHandler.syncId, slot, hotbarSlot, SlotActionType.SWAP, player);
        player.getInventory().updateItems();
        return true;
    }

    /**
     * 把残留在「鼠标上」的那组物品放回一个空槽（自愈用）。
     *
     * <p>只往<b>玩家自己的空槽</b>放，绝不丢、绝不和别人换：
     * 若服务端光标真是空的（客户端预测残留），这一下只是「拿了个空气」，无害；
     * 若服务端光标真拿着东西，这一下就正好把它放回去 —— 两种情况下都不会掉物品。
     */
    public static boolean placeCursorIntoFreeSlot() {
        PlayerEntity player = InventoryUtil.mc.player;
        if (player == null || player.currentScreenHandler == null) {
            return false;
        }
        ScreenHandler handler = player.currentScreenHandler;
        ItemStack cursor = handler.getCursorStack();
        if (cursor.isEmpty()) {
            return false;
        }
        for (Slot slot : handler.slots) {
            if (slot.inventory != player.getInventory() || !slot.isEnabled() || !slot.getStack().isEmpty() || !slot.canInsert(cursor)) {
                continue;
            }
            InventoryUtil.mc.interactionManager.clickSlot(handler.syncId, slot.id, 0, SlotActionType.PICKUP, player);
            return true;
        }
        return false;
    }

    /**
     * 登记一次"待服务端确认"的 PickFromInventory 交换。
     *
     * 只登记正向交换（目标槽在 9..35），换回那一半不校验；判定结果写入 pickSwapState，
     * 一旦判为失效就用 ClickSlot 走到底，不会每 tick 反复试错。
     */
    private static void trackPickSwap(int slot, int selectedSlot) {
        if (pickSwapState == PICK_SWAP_WORKING || InventoryUtil.mc.player == null) {
            return;
        }
        if (slot < 9 || slot > 35 || selectedSlot < 0 || selectedSlot > 8) {
            return;
        }
        ItemStack expected = InventoryUtil.mc.player.getInventory().getStack(slot);
        if (expected.isEmpty()) {
            return;
        }
        // 同一时刻只保留一个探针：多模块同 tick 交替交换时不会互相污染判定
        if (!pickSwapProbes.isEmpty()) {
            return;
        }
        pickSwapProbes.add(new PickSwapProbe(slot, selectedSlot, expected.getItem()));
    }

    /** 每个客户端 tick 检查探针：生效→标记可用；超时→标记失效并提示一次 */
    public static void tickPickSwapWatchdog() {
        if (InventoryUtil.mc.player == null || InventoryUtil.mc.world == null) {
            InventoryUtil.resetPickSwapState();
            return;
        }
        if (InventoryUtil.mc.world != pickSwapWorld) {
            // 换服/换维度：重新探测，避免把上一台的结论带过来
            pickSwapWorld = InventoryUtil.mc.world;
            InventoryUtil.resetPickSwapState();
        }
        if (pickSwapProbes.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (PickSwapProbe probe : pickSwapProbes) {
            ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(probe.selectedSlot);
            if (stack.getItem() == probe.expectedItem) {
                pickSwapState = PICK_SWAP_WORKING;
                pickSwapProbes.clear();
                return;
            }
            if (now - probe.sentAt < PICK_SWAP_TIMEOUT_MS) {
                continue;
            }
            pickSwapState = PICK_SWAP_BROKEN;
            pickSwapProbes.clear();
            if (!pickSwapWarned) {
                pickSwapWarned = true;
                CommandManager.sendMessage("§c本服不认拾取切换发包，已自动改用点击交换（反作弊-PickSwap 本次会话停用）");
            }
            return;
        }
    }

    private static void resetPickSwapState() {
        pickSwapProbes.clear();
        pickSwapState = PICK_SWAP_UNKNOWN;
        pickSwapWorld = null;
    }

    public static int getPickSwapState() {
        return pickSwapState;
    }

    public static void switchToSlot(int slot) {
        InventoryUtil.mc.player.getInventory().selectedSlot = slot;
        mc.getNetworkHandler().sendPacket((Packet)new UpdateSelectedSlotC2SPacket(slot));
    }

    public static int findItem(Item input) {
        for (int i = 0; i < 9; ++i) {
            Item item = InventoryUtil.mc.player.getInventory().getStack(i).getItem();
            if (Item.getRawId((Item)item) != Item.getRawId((Item)input)) continue;
            return i;
        }
        return -1;
    }

    public static int getFood() {
        for (int i = 0; i < 9; ++i) {
            if (!InventoryUtil.mc.player.getInventory().getStack(i).getComponents().contains(DataComponentTypes.FOOD)) continue;
            return i;
        }
        return -1;
    }

    public static int getPotionCount(StatusEffect targetEffect) {
        int count = 0;
        for (int i = 35; i >= 0; --i) {
            ItemStack itemStack = InventoryUtil.mc.player.getInventory().getStack(i);
            if (Item.getRawId((Item)itemStack.getItem()) != Item.getRawId((Item)Items.SPLASH_POTION)) continue;
            PotionContentsComponent potionContentsComponent = (PotionContentsComponent)itemStack.getOrDefault(DataComponentTypes.POTION_CONTENTS, (Object)PotionContentsComponent.DEFAULT);
            for (StatusEffectInstance effect : potionContentsComponent.getEffects()) {
                if (effect.getEffectType().value() != targetEffect) continue;
                count += itemStack.getCount();
            }
        }
        return count;
    }

    public static int getItemCount(Class<?> clazz) {
        int count = 0;
        // [FPS 优化] 直接在 36 个槽位上遍历，不再构造 HashMap<Integer,ItemStack> 并做 36 次 Integer 装箱
        for (int i = 0; i < 36; ++i) {
            ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(i);
            if (!(stack.getItem() instanceof BlockItem) || !clazz.isInstance(((BlockItem)stack.getItem()).getBlock())) continue;
            count += stack.getCount();
        }
        return count;
    }

    public static int getItemCount(Item item) {
        int count = 0;
        // [FPS 优化] 同上：去掉 HashMap + 装箱
        for (int i = 0; i < 36; ++i) {
            ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(i);
            if (stack.getItem() != item) continue;
            count += stack.getCount();
        }
        if (InventoryUtil.mc.player.getOffHandStack().getItem() == item) {
            count += InventoryUtil.mc.player.getOffHandStack().getCount();
        }
        return count;
    }

    public static int findClass(Class<?> clazz) {
        for (int i = 0; i < 9; ++i) {
            ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(i);
            if (stack == ItemStack.EMPTY) continue;
            if (clazz.isInstance(stack.getItem())) {
                return i;
            }
            if (!(stack.getItem() instanceof BlockItem) || !clazz.isInstance(((BlockItem)stack.getItem()).getBlock())) continue;
            return i;
        }
        return -1;
    }

    public static int findClassInventorySlot(Class<?> clazz) {
        if (AntiCheat.INSTANCE.priorHotbar.getValue()) {
            for (int i = 0; i < 36; ++i) {
                ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(i);
                if (stack == ItemStack.EMPTY) continue;
                if (clazz.isInstance(stack.getItem())) {
                    return i < 9 ? i + 36 : i;
                }
                if (!(stack.getItem() instanceof BlockItem) || !clazz.isInstance(((BlockItem)stack.getItem()).getBlock())) continue;
                return i < 9 ? i + 36 : i;
            }
        } else {
            for (int i = 35; i >= 0; --i) {
                ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(i);
                if (stack == ItemStack.EMPTY) continue;
                if (clazz.isInstance(stack.getItem())) {
                    return i < 9 ? i + 36 : i;
                }
                if (!(stack.getItem() instanceof BlockItem) || !clazz.isInstance(((BlockItem)stack.getItem()).getBlock())) continue;
                return i < 9 ? i + 36 : i;
            }
        }
        return -1;
    }

    public static int findBlock(Block blockIn) {
        for (int i = 0; i < 9; ++i) {
            ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(i);
            if (stack == ItemStack.EMPTY || !(stack.getItem() instanceof BlockItem) || ((BlockItem)stack.getItem()).getBlock() != blockIn) continue;
            return i;
        }
        return -1;
    }

    public static int findUnBlock() {
        for (int i = 0; i < 9; ++i) {
            ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(i);
            if (stack.getItem() instanceof BlockItem) continue;
            return i;
        }
        return -1;
    }

    public static int findBlock() {
        for (int i = 0; i < 9; ++i) {
            ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(i);
            if (!(stack.getItem() instanceof BlockItem) || BlockUtil.isClickable(Block.getBlockFromItem((Item)stack.getItem())) || ((BlockItem)stack.getItem()).getBlock() == Blocks.COBWEB) continue;
            return i;
        }
        return -1;
    }

    public static int findBlockInventorySlot(Block block) {
        return InventoryUtil.findItemInventorySlot(block.asItem());
    }

    public static int findItemInventorySlot(Item item) {
        if (AntiCheat.INSTANCE.priorHotbar.getValue()) {
            return InventoryUtil.findItemInventorySlotFromZero(item.asItem());
        }
        for (int i = 35; i >= 0; --i) {
            ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(i);
            if (stack.getItem() != item) continue;
            return i < 9 ? i + 36 : i;
        }
        return -1;
    }

    public static int findItemInventorySlotFromZero(Item item) {
        for (int i = 0; i < 36; ++i) {
            ItemStack stack = InventoryUtil.mc.player.getInventory().getStack(i);
            if (stack.getItem() != item) continue;
            return i < 9 ? i + 36 : i;
        }
        return -1;
    }

    // [FPS 优化] 已不推荐使用：每次调用都会新建 HashMap 并产生 36 次 Integer 装箱。
    // 仓库内所有调用点已改为直接索引遍历 getInventory().getStack(i)（i = 0..35）。
    // 保留此方法仅为兼容外部调用，请勿在新代码中使用。
    @Deprecated
    public static Map<Integer, ItemStack> getInventoryAndHotbarSlots() {
        HashMap<Integer, ItemStack> fullInventorySlots = new HashMap<Integer, ItemStack>();
        for (int current = 0; current <= 35; ++current) {
            fullInventorySlots.put(current, InventoryUtil.mc.player.getInventory().getStack(current));
        }
        return fullInventorySlots;
    }
}

