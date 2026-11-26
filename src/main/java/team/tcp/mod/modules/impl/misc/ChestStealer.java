/*
 * Ported from AlienV4 (dev.luminous.mod.modules.impl.misc.ChestStealer)
 * 重命名：Alien -> tcp；Alien.KIT_CONFIG -> tcp.KIT_CONFIG
 * 依赖确认：KitConfigManager(tcp.KIT_CONFIG)、PacketMine.INSTANCE、InventoryUtil、BlockUtil、Timer
 */
package team.tcp.mod.modules.impl.misc;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.core.Manager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.combat.AutoRegear;
import team.tcp.mod.modules.impl.player.PacketMine;
import team.tcp.mod.modules.settings.impl.BindSetting;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import it.unimi.dsi.fastutil.ints.Int2ObjectArrayMap;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.gui.screen.ingame.ShulkerBoxScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.registry.Registries;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;

public class ChestStealer extends Module {
    /**
     * 全局实例：给 AutoRegear 之类同样会「换手开界面」的模块查询忙闲。
     * 这类模块单例注册都在 tcp.java 里，字段只是让外部能拿到同一个对象。
     */
    public static ChestStealer INSTANCE;

    private final BooleanSetting rotate;
    private final BooleanSetting autoDisable;
    private final SliderSetting disableTime;
    private final SliderSetting range;
    private final SliderSetting minRange;
    private final BooleanSetting inventory;
    private final BooleanSetting mine;
    private final BooleanSetting shulkerBox;
    private final BooleanSetting chest;
    private final BooleanSetting closeGUI;
    private final BindSetting placeKey;
    private final SliderSetting delay;
    private final EnumSetting<ChestStealer.TakeMode> takeMode;
    private boolean wasPlaceKeyPressed;
    private final Timer timer = new Timer();
    private final Timer delayTimer = new Timer();
    private final Timer timeoutTimer = new Timer();
    /** 开盒重试节流：旧实现每 tick 点一次（20 次/秒），服务端按真实右键处理，属于交互频率异常 */
    private final Timer openRetryTimer = new Timer();
    private int openAttempts;
    /** 本次补给流程已经跑了多久：用来兜住"放置被服务端拒 → 盒子永不出现"的静默卡死 */
    private final Timer flowTimer = new Timer();
    private final Map<Integer, Item> desiredInventory = new HashMap<>();
    private final List<BlockPos> openList = new ArrayList<>();
    private BlockPos placePos;
    private BlockPos openPos;
    private boolean opened;
    private boolean wasInGui = false;

    public ChestStealer() {
        super("ChestStealer", Module.Category.World);
        this.takeMode = this.add(new EnumSetting<>("TakeMode", ChestStealer.TakeMode.PickClick));
        this.autoDisable = this.add(new BooleanSetting("AutoDisable", false));
        this.disableTime = this.add(new SliderSetting("DisableTime", 500, 0, 1000));
        this.delay = this.add(new SliderSetting("Delay", 0.0, 0.0, 500.0, 10.0));
        this.range = this.add(new SliderSetting("Range", 4.0, 0.0, 6.0, 0.1));
        this.minRange = this.add(new SliderSetting("MinRange", 1.0, 0.0, 3.0, 0.1));
        this.inventory = this.add(new BooleanSetting("InventorySwap", true));
        this.mine = this.add(new BooleanSetting("Mine", false));
        this.rotate = this.add(new BooleanSetting("Rotate", true));
        this.shulkerBox = this.add(new BooleanSetting("ShulkerBox", true));
        this.chest = this.add(new BooleanSetting("Chest", false));
        this.closeGUI = this.add(new BooleanSetting("CloseGUI", false));
        this.placeKey = this.add(new BindSetting("PlaceKey", -1));
        INSTANCE = this;
        this.setChinese("\u667a\u80fd\u8865\u7ed9");
    }

    /**
     * 是否正在执行补给流程（可能已经开了界面，也可能还在换手/放盒的路上）。
     * 与 AutoRegear.isBusy() 对称：双方用它做互斥，避免同时抢同一个方块和界面。
     */
    public boolean isBusy() {
        return this.opened || this.placePos != null || this.openPos != null;
    }

    @Override
    public void onEnable() {
        this.opened = false;
        this.openPos = null;
        this.placePos = null;
        this.timeoutTimer.reset();
        this.delayTimer.reset();
        this.openRetryTimer.reset();
        this.flowTimer.reset();
        this.openAttempts = 0;
        this.desiredInventory.clear();
        this.openList.clear();

        try {
            this.loadKit();
        } catch (IOException | NumberFormatException e) {
            e.printStackTrace();
            this.sendMessage(TranslationDict.tr("\u00a7cFailed to load kit!", "\u00a7c\u52a0\u8f7d\u5957\u88c5\u5931\u8d25\uff01"));
            this.disable();
            return;
        }

        if (this.desiredInventory.isEmpty()) {
            String currentKit = tcp.KIT_CONFIG != null ? tcp.KIT_CONFIG.getCurrentKit() : "";
            if (currentKit.isEmpty()) {
                this.sendMessage(TranslationDict.tr("\u00a7cNo kit selected. Use /kit load <name> to load a kit first.", "\u00a7c\u672a\u9009\u62e9\u5957\u88c5\u3002\u8bf7\u5148\u7528 /kit load <name> \u52a0\u8f7d\u5957\u88c5\u3002"));
            } else {
                this.sendMessage(TranslationDict.tr("\u00a7cKit [", "\u00a7c\u5957\u88c5 [") + currentKit + TranslationDict.tr("] is empty or not found!", "] \u4e3a\u7a7a\u6216\u672a\u627e\u5230\uff01"));
            }

            this.disable();
        }
    }

    @Override
    public void onDisable() {
        this.opened = false;
        if (this.mine.getValue() && this.placePos != null && this.closeGUI.getValue()) {
            PacketMine.INSTANCE.mine(this.placePos);
        }

        this.placePos = null;
        this.openPos = null;
        this.desiredInventory.clear();
        this.openList.clear();
    }

    public void reloadKit() {
        this.desiredInventory.clear();

        try {
            this.loadKit();
            String currentKit = tcp.KIT_CONFIG != null ? tcp.KIT_CONFIG.getCurrentKit() : "";
            if (!this.desiredInventory.isEmpty()) {
                this.sendMessage(TranslationDict.tr("\u00a7fKit [", "\u00a7f\u5957\u88c5 [") + currentKit + TranslationDict.tr("] reloaded", "] \u5df2\u91cd\u65b0\u52a0\u8f7d"));
            } else if (!currentKit.isEmpty()) {
                this.sendMessage(TranslationDict.tr("\u00a7cKit [", "\u00a7c\u5957\u88c5 [") + currentKit + TranslationDict.tr("] is empty or not found!", "] \u4e3a\u7a7a\u6216\u672a\u627e\u5230\uff01"));
            }
        } catch (IOException | NumberFormatException e) {
            e.printStackTrace();
            this.sendMessage(TranslationDict.tr("\u00a7cFailed to reload kit!", "\u00a7c\u91cd\u65b0\u52a0\u8f7d\u5957\u88c5\u5931\u8d25\uff01"));
        }
    }

    private void loadKit() throws IOException, NumberFormatException {
        String currentKit = tcp.KIT_CONFIG != null ? tcp.KIT_CONFIG.getCurrentKit() : "";
        if (currentKit.isEmpty()) {
            return;
        }

        File file = Manager.getFile(currentKit + ".kit");
        if (!file.exists()) {
            return;
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split(":");
                if (parts.length < 2) {
                    continue;
                }
                try {
                    int slot = Integer.parseInt(parts[0]);
                    String key = parts[1];
                    Item item = Items.AIR;
                    for (Item i : Registries.ITEM) {
                        if (i.getTranslationKey().equals(key) || i.toString().contains(key)) {
                            item = i;
                            break;
                        }
                    }
                    if (item != Items.AIR) {
                        this.desiredInventory.put(slot, item);
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
    }

    private void doPlace() {
        ClientPlayerEntity player = mc.player;
        ClientWorld world = mc.world;
        int oldSlot = player.getInventory().selectedSlot;
        double distance = 100.0;
        BlockPos bestPos = null;
        float rangeVal = (float)this.range.getValue();
        float minRangeVal = (float)this.minRange.getValue();

        for (BlockPos pos : BlockUtil.getSphere(rangeVal)) {
            if (world.isAir(pos.up())) {
                BlockPos belowPos = pos.down();
                BlockState belowState = world.getBlockState(belowPos);
                if (!belowState.isAir()
                    && belowState.isSolidBlock(world, belowPos)
                    && !(MathHelper.sqrt((float)player.squaredDistanceTo(pos.toCenterPos())) < minRangeVal)
                    && BlockUtil.clientCanPlace(pos, false)
                    && BlockUtil.isStrictDirection(belowPos, Direction.UP)
                    && BlockUtil.canClick(belowPos)) {
                    double currentDistance = MathHelper.sqrt((float)player.squaredDistanceTo(pos.toCenterPos()));
                    if (bestPos == null || currentDistance < distance) {
                        distance = currentDistance;
                        bestPos = pos;
                    }
                }
            }
        }

        if (bestPos != null) {
            int containerSlot = this.findContainer();
            if (containerSlot == -1) {
                this.sendMessage(TranslationDict.tr("\u00a74No shulkerbox or enderchest found.", "\u00a74\u672a\u627e\u5230\u6f5c\u5f71\u76d2\u6216\u672b\u5f71\u7bb1\u3002"));
            } else {
                // [第 15 轮·关键修复] 换手 → 放置 → 还手 必须当成一个整体。
                //
                // 走 InventorySwap 时用的是 SWAP：潜影盒进手上、手上那格（多半是镐子）进主背包，
                // 放完必须换回来。旧实现中间只要抛一次异常 / 提前 return，还手就没了 ——
                // 镐子被永久留在主背包里，也就是业主说的「智能补给的时候镐子会回到背包里」。
                if (this.inventory.getValue()) {
                    InventoryUtil.inventorySwap(containerSlot, oldSlot);
                    try {
                        this.placeBlock(bestPos);
                    } finally {
                        InventoryUtil.inventorySwap(containerSlot, oldSlot);
                    }
                } else {
                    InventoryUtil.switchToSlot(containerSlot);
                    try {
                        this.placeBlock(bestPos);
                    } finally {
                        InventoryUtil.switchToSlot(oldSlot);
                    }
                }

                this.placePos = bestPos;
                this.openAttempts = 0;
                this.openRetryTimer.reset();
                this.flowTimer.reset();
                this.timer.reset();
            }
        } else {
            this.sendMessage(TranslationDict.tr("\u00a74No place position found.", "\u00a74\u672a\u627e\u5230\u653e\u7f6e\u4f4d\u7f6e\u3002"));
        }
    }

    private void placeBlock(BlockPos pos) {
        BlockUtil.clickBlock(pos.down(), Direction.UP, this.rotate.getValue());
    }

    private int findContainer() {
        ClientPlayerEntity player = mc.player;
        PlayerInventory inventory = player.getInventory();
        boolean invMode = this.inventory.getValue();
        if (invMode) {
            for (int i = 0; i < 36; i++) {
                ItemStack stack = inventory.getStack(i);
                if (!stack.isEmpty() && stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock) {
                    return i < 9 ? i + 36 : i;
                }
            }
        } else {
            int slot = InventoryUtil.findClass(ShulkerBoxBlock.class);
            if (slot != -1) {
                return slot;
            }
        }

        if (invMode) {
            for (int i = 0; i < 36; i++) {
                ItemStack stack = inventory.getStack(i);
                if (!stack.isEmpty() && stack.getItem() == Items.ENDER_CHEST) {
                    return i < 9 ? i + 36 : i;
                }
            }

            return -1;
        } else {
            return InventoryUtil.findItem(Items.ENDER_CHEST);
        }
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        // 自动补给（AutoRegear）正在跑它的开盒流程时整段让路：
        // 两边都会换手、点方块、开界面，同时跑就会互相顶掉界面，
        // 表现正是业主说的「自动补充和智能补给的联动有问题」。
        if (AutoRegear.isBusy()) {
            return;
        }
        if (mc.player != null && mc.world != null) {
            ClientPlayerEntity player = mc.player;
            ClientWorld world = mc.world;
            this.openList.removeIf(pos -> {
                Block block = world.getBlockState(pos).getBlock();
                return !(block instanceof ShulkerBoxBlock) && block != Blocks.ENDER_CHEST;
            });
            boolean isInGui = mc.currentScreen != null;
            boolean isInShulkerGui = mc.currentScreen instanceof ShulkerBoxScreen;
            ScreenHandler currentHandler = player.currentScreenHandler;
            boolean isInChestGui = currentHandler instanceof GenericContainerScreenHandler;

            this.wasInGui = isInGui;
            if (!isInGui || !isInShulkerGui && !isInChestGui) {
                if (this.opened) {
                    this.opened = false;
                    this.placePos = null;
                    this.delayTimer.reset();
                    if (this.mine.getValue() && this.openPos != null && this.closeGUI.getValue()) {
                        if (world.getBlockState(this.openPos).getBlock() instanceof ShulkerBoxBlock) {
                            PacketMine.INSTANCE.mine(this.openPos);
                        } else {
                            this.openPos = null;
                        }
                    }

                    if (this.autoDisable.getValue()) {
                        this.disable();
                    }
                } else if (this.placePos == null) {
                    boolean isPlaceKeyPressed = this.placeKey.isPressed();
                    if (isPlaceKeyPressed && !this.wasPlaceKeyPressed && this.findContainer() != -1) {
                        this.doPlace();
                    }

                    this.wasPlaceKeyPressed = isPlaceKeyPressed;
                } else {
                    Block block = world.getBlockState(this.placePos).getBlock();
                    if (block instanceof ShulkerBoxBlock || block == Blocks.ENDER_CHEST) {
                        // 潜影盒的"嘴"被堵住时服务端一定拒绝，点 15 次也没用 -> 直接给结论
                        if (block instanceof ShulkerBoxBlock && !canOpenShulker(this.placePos)) {
                            if (this.flowTimer.passed(600L)) {
                                this.sendMessage(TranslationDict.tr("§4Shulker mouth is blocked - cannot open.", "§4潜影盒开口被挡住，打不开。"));
                                this.placePos = null;
                            }
                            this.timeoutTimer.reset();
                            return;
                        }
                        // [第 15 轮] 节流到 150ms 一次、最多 15 次：旧实现是"每 tick 点一次"，
                        // 服务端把它当真实右键处理，反作弊那边是明确的交互频率异常，
                        // 还会把刚打开的界面顶掉 —— 这就是"放下去打不开"的一条真凶。
                        if (this.openRetryTimer.passed(150L) && this.openAttempts < 15) {
                            ++this.openAttempts;
                            this.openRetryTimer.reset();
                            this.timeoutTimer.reset();
                            this.flowTimer.reset();
                            this.openPos = this.placePos;
                            // 用"真正朝着玩家"的面：通用的 getClickSide 会挑到被方块/身体挡住的侧面，
                            // 服务端判「没看着方块」而拒绝 —— 也就是"有些角度怎么都打不开"
                            BlockUtil.clickBlock(this.placePos, BlockUtil.clickSideFacing(this.placePos, true), this.rotate.getValue());
                        }
                    } else if (this.flowTimer.passed(2500L)) {
                        // 放下去了、但客户端世界里一直没出现这个方块 -> 放置被拒，别再静默挂着
                        this.sendMessage(TranslationDict.tr("§4Container never showed up - placement was rejected. Stopped.", "§4潜影盒没放下来（放置被拒），已停止。"));
                        this.placePos = null;
                    }
                }
            } else {
                this.opened = true;
                if (this.openPos != null) {
                    this.openList.add(this.openPos);
                }

                // [第 15 轮] 光标上捏着东西时一个槽位都不点。
                // 下面三种取物方式都建立在"第一次点击是空手抓取"之上（Batch 甚至是手搓
                // ClickSlotC2SPacket 并假设光标为空）：光标非空时整串动作会反过来，
                // 把玩家背包里的东西塞进盒子 —— 玩家看到的就是"东西怎么自己回去了"。
                if (!player.currentScreenHandler.getCursorStack().isEmpty()) {
                    this.timeoutTimer.reset();
                    return;
                }

                ScreenHandler handler = player.currentScreenHandler;
                if (handler instanceof ShulkerBoxScreenHandler && this.shulkerBox.getValue()) {
                    this.processContainer(handler, handler.syncId);
                } else {
                    if (handler instanceof GenericContainerScreenHandler && this.chest.getValue()) {
                        this.processContainer(handler, handler.syncId);
                    }
                }
            }
        }
    }

    /**
     * 潜影盒的"嘴"是不是通的（与 AutoRegear 同款判断）。
     *
     * <p>服务端在 {@code ShulkerBoxBlock.onUse} 里会检查<b>盒子朝向那一格</b>能不能通行，
     * 被方块堵住时点击一律无效。不先判这一条就会对着一个永远打不开的盒子空点重试。
     */
    private static boolean canOpenShulker(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof ShulkerBoxBlock)) {
            return false;
        }
        BlockPos front = pos.offset(state.get(ShulkerBoxBlock.FACING));
        return mc.world.getBlockState(front).getCollisionShape(mc.world, front).isEmpty();
    }

    private void processContainer(ScreenHandler handler, int syncId) {
        int delayMs = this.delay.getValueInt();
        if (delayMs <= 0 || this.delayTimer.passedMs(delayMs)) {
            switch (this.takeMode.getValue()) {
                case PickClick:
                    this.performStealing(handler, syncId);
                    break;
                case Batch:
                    this.performStealingBatch(handler, syncId);
                    break;
                case Swap:
                    this.performStealingSwap(handler, syncId);
            }

            this.delayTimer.reset();
        }
    }

    private void performStealingBatch(ScreenHandler handler, int syncId) {
        ClientPlayerEntity player = mc.player;
        if (player != null) {
            List<ItemStack> containerSnapshot = new ArrayList<>(27);

            for (int i = 0; i < 27; i++) {
                containerSnapshot.add(handler.getSlot(i).getStack().copy());
            }

            PlayerInventory playerInv = player.getInventory();
            List<ItemStack> invSnapshot = new ArrayList<>(36);

            for (int i = 0; i < 36; i++) {
                invSnapshot.add(playerInv.getStack(i).copy());
            }

            List<ClickSlotC2SPacket> packets = new ArrayList<>();
            int stateId = handler.getRevision();

            for (Entry<Integer, Item> entry : this.desiredInventory.entrySet()) {
                int targetSlot = entry.getKey();
                Item targetItem = entry.getValue();
                ItemStack current = invSnapshot.get(targetSlot);
                if (current.isEmpty() || current.getItem() == targetItem) {
                    int need = targetItem.getMaxCount() - current.getCount();
                    if (need > 0) {
                        for (int contSlot = 0; contSlot < 27 && need > 0; contSlot++) {
                            ItemStack contStack = containerSnapshot.get(contSlot);
                            if (!contStack.isEmpty() && contStack.getItem() == targetItem) {
                                int take = Math.min(contStack.getCount(), need);
                                int containerWindowId = handler.getSlot(contSlot).id;
                                int invWindowId = this.getWindowSlotIdForInventory(handler, targetSlot);
                                if (invWindowId != -1) {
                                    if (targetSlot >= 0 && targetSlot <= 8) {
                                        packets.add(
                                            new ClickSlotC2SPacket(
                                                syncId, stateId, containerWindowId, targetSlot, SlotActionType.SWAP, ItemStack.EMPTY, new Int2ObjectArrayMap<>()
                                            )
                                        );
                                    } else {
                                        packets.add(
                                            new ClickSlotC2SPacket(
                                                syncId, stateId, containerWindowId, 0, SlotActionType.PICKUP, ItemStack.EMPTY, new Int2ObjectArrayMap<>()
                                            )
                                        );
                                        packets.add(
                                            new ClickSlotC2SPacket(
                                                syncId, stateId, invWindowId, 0, SlotActionType.PICKUP, ItemStack.EMPTY, new Int2ObjectArrayMap<>()
                                            )
                                        );
                                    }

                                    contStack.decrement(take);
                                    if (current.isEmpty()) {
                                        current = new ItemStack(targetItem, take);
                                    } else {
                                        current.increment(take);
                                    }

                                    invSnapshot.set(targetSlot, current);
                                    need -= take;
                                }
                            }
                        }
                    }
                }
            }

            if (mc.getNetworkHandler() != null) {
                for (ClickSlotC2SPacket packet : packets) {
                    mc.getNetworkHandler().sendPacket(packet);
                }
            }

            if (this.isKitted() && this.closeGUI.getValue()) {
                player.closeHandledScreen();
            }
        }
    }

    private int getWindowSlotIdForInventory(ScreenHandler handler, int invSlot) {
        for (Slot slot : handler.slots) {
            if (slot.inventory == mc.player.getInventory() && slot.getIndex() == invSlot) {
                return slot.id;
            }
        }

        return -1;
    }

    private void performStealing(ScreenHandler handler, int syncId) {
        ClientPlayerEntity player = mc.player;
        ClientPlayerInteractionManager interactionManager = mc.interactionManager;
        PlayerInventory playerInventory = player.getInventory();

        try {
            int maxIterations = 100;
            int iteration = 0;

            boolean stoleInThisIteration;
            do {
                stoleInThisIteration = false;
                iteration++;
                if (iteration > maxIterations || mc.player == null || mc.player.currentScreenHandler != handler) {
                    break;
                }

                for (Entry<Integer, Item> entry : this.desiredInventory.entrySet()) {
                    if (mc.player == null || mc.player.currentScreenHandler != handler) {
                        break;
                    }

                    int targetSlot = entry.getKey();
                    Item targetItem = entry.getValue();
                    ItemStack playerStack = playerInventory.getStack(targetSlot);
                    if (!(mc.currentScreen instanceof ShulkerBoxScreen)
                        || playerStack.isEmpty()
                        || !(playerStack.getItem() instanceof BlockItem blockItem)
                        || !(blockItem.getBlock() instanceof ShulkerBoxBlock)) {
                        boolean needItem = playerStack.isEmpty() || playerStack.getItem() != targetItem || playerStack.getCount() < playerStack.getMaxCount();
                        if (needItem) {
                            for (int i = 0; i < 27; i++) {
                                Slot slot = handler.getSlot(i);
                                if (slot != null) {
                                    ItemStack containerStack = slot.getStack();
                                    if (!containerStack.isEmpty() && containerStack.getItem() == targetItem) {
                                        boolean canTake = true;
                                        if (!playerStack.isEmpty() && playerStack.getItem() == targetItem) {
                                            if (playerStack.getCount() >= playerStack.getMaxCount()) {
                                                canTake = false;
                                            } else if (!ItemStack.areItemsAndComponentsEqual(playerStack, containerStack)) {
                                                canTake = false;
                                            }
                                        }

                                        if (canTake) {
                                            int windowSlotId = this.getWindowSlotIdForInventory(handler, targetSlot);
                                            // -1 时绝不能点：clickSlot(-1) 语义是"点到窗口外"，
                                            // 也就是把刚抓起来的东西直接丢到地上
                                            if (windowSlotId == -1) {
                                                continue;
                                            }
                                            interactionManager.clickSlot(syncId, slot.id, 0, SlotActionType.PICKUP, player);
                                            interactionManager.clickSlot(syncId, windowSlotId, 0, SlotActionType.PICKUP, player);
                                            if (!player.currentScreenHandler.getCursorStack().isEmpty()) {
                                                interactionManager.clickSlot(syncId, slot.id, 0, SlotActionType.PICKUP, player);
                                            }

                                            stoleInThisIteration = true;
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } while (stoleInThisIteration && mc.player != null && mc.player.currentScreenHandler == handler);

            if (mc.player != null) {
                mc.player.getInventory().updateItems();
            }

            if (this.isKitted() && this.closeGUI.getValue() && mc.player != null) {
                mc.player.closeHandledScreen();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void performStealingSwap(ScreenHandler handler, int syncId) {
        ClientPlayerEntity player = mc.player;
        if (player == null) {
            return;
        }
        ClientPlayerInteractionManager interactionManager = mc.interactionManager;
        PlayerInventory playerInventory = player.getInventory();
        boolean isShulkerContainer = handler instanceof ShulkerBoxScreenHandler;
        Iterator<Entry<Integer, Item>> iterator = this.desiredInventory.entrySet().iterator();

        while (true) {
            int targetSlot;
            Item targetItem;
            ItemStack playerStack;
            while (true) {
                if (!iterator.hasNext()) {
                    player.getInventory().updateItems();
                    if (this.isKitted() && this.closeGUI.getValue()) {
                        player.closeHandledScreen();
                    }

                    return;
                }

                Entry<Integer, Item> entry = iterator.next();
                targetSlot = entry.getKey();
                targetItem = entry.getValue();
                playerStack = playerInventory.getStack(targetSlot);
                if ((playerStack.isEmpty() || playerStack.getItem() != targetItem || playerStack.getCount() < targetItem.getMaxCount())
                    && (!isShulkerContainer || !this.isShulkerBoxItem(playerStack))) {
                    if (playerStack.isEmpty() || playerStack.getItem() == targetItem) {
                        break;
                    }

                    int emptyContainerSlot = -1;

                    for (int i = 0; i < 27; i++) {
                        if (handler.getSlot(i).getStack().isEmpty()) {
                            emptyContainerSlot = i;
                            break;
                        }
                    }

                    if (emptyContainerSlot != -1) {
                        interactionManager.clickSlot(syncId, this.getWindowSlotIdForInventory(handler, targetSlot), 0, SlotActionType.PICKUP, player);
                        interactionManager.clickSlot(syncId, handler.getSlot(emptyContainerSlot).id, 0, SlotActionType.PICKUP, player);
                        if (!player.currentScreenHandler.getCursorStack().isEmpty()) {
                            interactionManager.clickSlot(syncId, this.getWindowSlotIdForInventory(handler, targetSlot), 0, SlotActionType.PICKUP, player);
                        }

                        playerStack = playerInventory.getStack(targetSlot);
                        break;
                    }
                }
            }

            int need = targetItem.getMaxCount() - (playerStack.isEmpty() ? 0 : playerStack.getCount());
            if (need > 0) {
                for (int contSlot = 0; contSlot < 27 && need > 0; contSlot++) {
                    ItemStack contStack = handler.getSlot(contSlot).getStack();
                    if (!contStack.isEmpty() && contStack.getItem() == targetItem && (!isShulkerContainer || !this.isShulkerBoxItem(contStack))) {
                        int take = Math.min(contStack.getCount(), need);
                        interactionManager.clickSlot(syncId, handler.getSlot(contSlot).id, 0, SlotActionType.PICKUP, player);
                        interactionManager.clickSlot(syncId, this.getWindowSlotIdForInventory(handler, targetSlot), 0, SlotActionType.PICKUP, player);
                        if (!player.currentScreenHandler.getCursorStack().isEmpty()) {
                            interactionManager.clickSlot(syncId, handler.getSlot(contSlot).id, 0, SlotActionType.PICKUP, player);
                        }

                        need -= take;
                    }
                }
            }
        }
    }

    private boolean isShulkerBoxItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        } else {
            return stack.getItem() instanceof BlockItem blockItem ? blockItem.getBlock() instanceof ShulkerBoxBlock : false;
        }
    }

    private boolean isKitted() {
        if (mc.player == null) {
            return false;
        }

        PlayerInventory playerInventory = mc.player.getInventory();
        if (this.takeMode.getValue() != ChestStealer.TakeMode.Batch && this.takeMode.getValue() != ChestStealer.TakeMode.Swap) {
            for (Entry<Integer, Item> entry : this.desiredInventory.entrySet()) {
                int slot = entry.getKey();
                Item item = entry.getValue();
                ItemStack stack = playerInventory.getStack(slot);
                if (stack.getItem() != item) {
                    return false;
                }

                if (!stack.isEmpty() && stack.getCount() < stack.getMaxCount()) {
                    return false;
                }
            }

            return true;
        } else {
            for (Entry<Integer, Item> entry : this.desiredInventory.entrySet()) {
                int slot = entry.getKey();
                Item item = entry.getValue();
                ItemStack stack = playerInventory.getStack(slot);
                if (stack.getItem() != item) {
                    return false;
                }

                if (stack.getCount() < stack.getMaxCount()) {
                    return false;
                }
            }

            return true;
        }
    }

    public enum TakeMode {
        PickClick,
        Batch,
        Swap
    }
}
