// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\combat\AntiRegear.java
/*
 * 迁移自 AlienV4 (dev.luminous.mod.modules.impl.combat.AntiRegear)
 * 重命名：dev.luminous -> team.tcp；AutoRegear 由 misc 包改指向本项目 combat 包
 * 依赖确认：BlockUtil.clickBlock/getClickSide/getTileEntities、PacketMine.getBreakPos/mine、
 *          Timer.passedMs、EnumSetting/SliderSetting(带可见性)/BooleanSetting、Module.onEnable/onDisable 均存在
 * 兼容处理：Alien 原 getBlock() 引用 other.ChestStealerTest.placePos，本项目无此类且
 *          misc.ChestStealer.placePos 为 private 无 getter，故移除该过滤条件（仅少一层排除，不影响主逻辑）
 */
package team.tcp.mod.modules.impl.combat;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.PlaceBlockEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.player.PacketMine;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.client.gui.screen.ingame.ShulkerBoxScreen;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

/**
 * 反补给：检测并处理敌方放置的潜影盒。
 * 支持 Mine（挖掉）/ Drop（开盒丢物）/ MineAndDrop（先丢物再挖）三种模式。
 */
public class AntiRegear extends Module {
    public static AntiRegear INSTANCE;
    public final List<BlockPos> safe = new ArrayList<>();
    private final EnumSetting<Mode> mode = this.add(new EnumSetting<>("Mode", Mode.Mine));
    private final SliderSetting safeRange = this.add(new SliderSetting("SafeRange", 2.0, 0.0, 8.0, 0.1));
    private final SliderSetting detectRange = this.add(new SliderSetting("DetectRange", 5.0, 0.0, 8.0, 0.1));
    private final SliderSetting takeRange = this.add(new SliderSetting("TakeRange", 5.0, 0.0, 8.0, 0.1));
    private final BooleanSetting checkSelf = this.add(new BooleanSetting("CheckSelf", true));
    private final SliderSetting safeSize = this.add(new SliderSetting("SafeSize", 1.0, 1.0, 5.0, 1.0, this.checkSelf::getValue));
    // 是否跳过 F 名单（好友）放置的补给；因客户端无法直接读取放置者，采用"新出现时近距离内是否存在好友"的启发式判定
    private final BooleanSetting checkFriend = this.add(new BooleanSetting("CheckFriend", false, () -> this.checkSelf.getValue()));
    private final SliderSetting friendRange = this.add(new SliderSetting("FriendRange", 6.0, 1.0, 12.0, 0.5, () -> this.checkSelf.getValue() && this.checkFriend.getValue()));
    private final BooleanSetting rotate = this.add(
        new BooleanSetting("Rotate", true, () -> this.mode.getValue() != Mode.Mine)
    );
    private final SliderSetting dropDelay = this.add(
        new SliderSetting(
            "DropDelay",
            0.0,
            0.0,
            500.0,
            10.0,
            () -> (this.mode.getValue() == Mode.Drop || this.mode.getValue() == Mode.MineAndDrop) && !this.instantDrop.getValue()
        )
    );
    private final BooleanSetting instantDrop = this.add(
        new BooleanSetting("InstantDrop", false, () -> this.mode.getValue() == Mode.Drop || this.mode.getValue() == Mode.MineAndDrop)
    );
    private final SliderSetting timeOut = this.add(
        new SliderSetting(
                "TimeOut",
                1000.0,
                0.0,
                5000.0,
                100.0,
                () -> this.mode.getValue() != Mode.Mine
            )
            .setSuffix("ms")
    );
    private BlockPos dropOpenPos = null;
    private boolean dropOpened = false;
    private final Timer dropTimer = new Timer();
    private final Timer openTimer = new Timer();
    private final Set<BlockPos> processed = new HashSet<>();
    private final Set<BlockPos> friendSafe = new HashSet<>();
    private BlockPos pendingMinePos = null;

    public AntiRegear() {
        super("AntiRegear", Module.Category.Combat);
        this.setChinese("反补给");
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        this.dropOpenPos = null;
        this.dropOpened = false;
        this.pendingMinePos = null;
        this.dropTimer.reset();
        this.openTimer.reset();
    }

    @Override
    public void onDisable() {
        this.dropOpenPos = null;
        this.dropOpened = false;
        this.pendingMinePos = null;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        this.safe.removeIf(pos -> !(mc.world.getBlockState(pos).getBlock() instanceof ShulkerBoxBlock));
        this.friendSafe.removeIf(pos -> !(mc.world.getBlockState(pos).getBlock() instanceof ShulkerBoxBlock));
        this.trimSafeList();
        this.updateFriendSafe();
        this.processed.removeIf(pos -> !(mc.world.getBlockState(pos).getBlock() instanceof ShulkerBoxBlock));
        if (this.pendingMinePos != null && !(mc.world.getBlockState(this.pendingMinePos).getBlock() instanceof ShulkerBoxBlock)) {
            this.processed.add(this.pendingMinePos);
            this.pendingMinePos = null;
        }

        if (this.pendingMinePos != null && this.mode.getValue() != Mode.Mine) {
            this.handlePendingMine();
        }

        switch (this.mode.getValue()) {
            case Mine:
                this.handleMine();
                break;
            case Drop:
                this.handleDrop();
                break;
            case MineAndDrop:
                this.handleMineAndDrop();
                break;
            case Empty:
                this.handleEmpty();
        }
    }

    /** 扫描潜影盒：若某只潜影盒未被自己/好友保护且出现时周边存在 F 名单好友，则加入好友保护集合。 */
    private void updateFriendSafe() {
        if (!this.checkFriend.getValue()) {
            return;
        }
        for (BlockEntity entity : BlockUtil.getTileEntities()) {
            if (!(entity instanceof ShulkerBoxBlockEntity shulker)) {
                continue;
            }
            BlockPos pos = shulker.getPos();
            if (this.friendSafe.contains(pos) || this.safe.contains(pos)) {
                continue;
            }
            if (this.hasFriendNearby(pos)) {
                this.friendSafe.add(pos);
            }
        }
    }

    private boolean hasFriendNearby(BlockPos pos) {
        if (tcp.FRIEND == null) {
            return false;
        }
        double range = this.friendRange.getValue();
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator()) {
                continue;
            }
            if (tcp.FRIEND.isFriend(player) && player.squaredDistanceTo(pos.toCenterPos()) <= range * range) {
                return true;
            }
        }
        return false;
    }

    private void handlePendingMine() {
        if (this.pendingMinePos != null) {
            if (!(mc.world.getBlockState(this.pendingMinePos).getBlock() instanceof ShulkerBoxBlock)) {
                this.processed.add(this.pendingMinePos);
                this.pendingMinePos = null;
            } else {
                double dist = MathHelper.sqrt((float)mc.player.squaredDistanceTo(this.pendingMinePos.toCenterPos()));
                if (!(dist > this.takeRange.getValue())) {
                    BlockPos currentMine = PacketMine.getBreakPos();
                    if (currentMine == null || !currentMine.equals(this.pendingMinePos)) {
                        PacketMine.INSTANCE.mine(this.pendingMinePos);
                    }
                }
            }
        }
    }

    private void handleMine() {
        if (PacketMine.getBreakPos() == null || !(mc.world.getBlockState(PacketMine.getBreakPos()).getBlock() instanceof ShulkerBoxBlock)) {
            ShulkerBoxBlockEntity entity = this.getBlock();
            if (entity != null) {
                double dist = MathHelper.sqrt((float)mc.player.squaredDistanceTo(entity.getPos().toCenterPos()));
                if (dist <= this.takeRange.getValue()) {
                    PacketMine.INSTANCE.mine(entity.getPos());
                }
            }
        }
    }

    private void handleDrop() {
        if (this.dropOpenPos != null && !(mc.world.getBlockState(this.dropOpenPos).getBlock() instanceof ShulkerBoxBlock)) {
            this.dropOpenPos = null;
            this.dropOpened = false;
        }

        if (mc.currentScreen instanceof ShulkerBoxScreen && this.dropOpenPos != null) {
            this.dropOpened = true;
            this.dropContents();
        } else {
            if (this.dropOpened) {
                this.dropOpened = false;
                this.dropOpenPos = null;
            }

            if (this.dropOpenPos != null) {
                if (this.openTimer.passedMs(this.timeOut.getValueInt())) {
                    this.pendingMinePos = this.dropOpenPos;
                    this.dropOpenPos = null;
                }
            } else {
                ShulkerBoxBlockEntity entity = this.getBlock();
                if (entity != null) {
                    this.openBox(entity.getPos());
                }
            }
        }
    }

    private void handleMineAndDrop() {
        if (this.pendingMinePos == null) {
            if (this.dropOpenPos != null && !(mc.world.getBlockState(this.dropOpenPos).getBlock() instanceof ShulkerBoxBlock)) {
                this.dropOpenPos = null;
                this.dropOpened = false;
            }

            if (mc.currentScreen instanceof ShulkerBoxScreen && this.dropOpenPos != null) {
                this.dropOpened = true;
                this.dropContents();
            } else {
                if (this.dropOpened) {
                    this.dropOpened = false;
                    this.dropOpenPos = null;
                }

                if (this.dropOpenPos != null) {
                    if (this.openTimer.passedMs(this.timeOut.getValueInt())) {
                        this.pendingMinePos = this.dropOpenPos;
                        this.dropOpenPos = null;
                    }
                } else {
                    ShulkerBoxBlockEntity entity = this.getBlock();
                    if (entity != null) {
                        this.openBox(entity.getPos());
                    }
                }
            }
        }
    }

    private void dropContents() {
        if (this.instantDrop.getValue()) {
            this.instantDropAll();
        } else {
            this.gradualDrop();
        }
    }

    /** 新模式：丢出箱子里全部物品（持续每 tick 全量清空，直到搬空后关闭并标记已处理，不挖箱）。 */
    private void handleEmpty() {
        if (this.dropOpenPos != null && !(mc.world.getBlockState(this.dropOpenPos).getBlock() instanceof ShulkerBoxBlock)) {
            this.dropOpenPos = null;
            this.dropOpened = false;
        }

        if (mc.currentScreen instanceof ShulkerBoxScreen && this.dropOpenPos != null) {
            this.dropOpened = true;
            this.emptyAll();
        } else {
            if (this.dropOpened) {
                this.dropOpened = false;
                this.dropOpenPos = null;
            }

            if (this.dropOpenPos != null) {
                if (this.openTimer.passedMs(this.timeOut.getValueInt())) {
                    this.processed.add(this.dropOpenPos);
                    this.dropOpenPos = null;
                }
            } else {
                ShulkerBoxBlockEntity entity = this.getBlock();
                if (entity != null) {
                    this.openBox(entity.getPos());
                }
            }
        }
    }

    /** 全量丢箱：每个 tick 把已打开潜影盒中所有非空槽全部丢出，丢空后关闭并标记已处理。 */
    private void emptyAll() {
        ShulkerBoxScreenHandler handler = (ShulkerBoxScreenHandler)mc.player.currentScreenHandler;
        boolean anyDropped = false;
        for (Slot slot : handler.slots) {
            if (slot.id >= 27) {
                break;
            }
            if (!slot.getStack().isEmpty()) {
                mc.interactionManager.clickSlot(handler.syncId, slot.id, 1, SlotActionType.THROW, mc.player);
                anyDropped = true;
            }
        }
        if (!anyDropped) {
            mc.player.closeHandledScreen();
            this.onBoxEmptied();
        }
    }

    private void instantDropAll() {
        ShulkerBoxScreenHandler handler = (ShulkerBoxScreenHandler)mc.player.currentScreenHandler;

        for (Slot slot : handler.slots) {
            if (slot.id >= 27) {
                break;
            }

            if (!slot.getStack().isEmpty()) {
                mc.interactionManager.clickSlot(handler.syncId, slot.id, 1, SlotActionType.THROW, mc.player);
            }
        }

        mc.player.closeHandledScreen();
        this.onBoxEmptied();
    }

    private void gradualDrop() {
        if (this.dropTimer.passedMs(this.dropDelay.getValueInt())) {
            ShulkerBoxScreenHandler handler = (ShulkerBoxScreenHandler)mc.player.currentScreenHandler;
            boolean anyDropped = false;

            for (Slot slot : handler.slots) {
                if (slot.id >= 27) {
                    break;
                }

                if (!slot.getStack().isEmpty()) {
                    mc.interactionManager.clickSlot(handler.syncId, slot.id, 1, SlotActionType.THROW, mc.player);
                    anyDropped = true;
                    break;
                }
            }

            if (!anyDropped) {
                mc.player.closeHandledScreen();
                this.onBoxEmptied();
            }

            this.dropTimer.reset();
        }
    }

    private void onBoxEmptied() {
        BlockPos boxPos = this.dropOpenPos;
        this.dropOpenPos = null;
        this.dropOpened = false;
        if (boxPos != null) {
            if (this.mode.getValue() == Mode.MineAndDrop) {
                this.pendingMinePos = boxPos;
            } else {
                this.processed.add(boxPos);
            }
        }
    }

    private void openBox(BlockPos pos) {
        double dist = MathHelper.sqrt((float)mc.player.squaredDistanceTo(pos.toCenterPos()));
        if (!(dist > this.takeRange.getValue())) {
            BlockUtil.clickBlock(pos, BlockUtil.getClickSide(pos), this.rotate.getValue());
            this.dropOpenPos = pos;
            this.dropTimer.reset();
            this.openTimer.reset();
        }
    }

    @EventListener
    public void onPlace(PlaceBlockEvent event) {
        if (event.block instanceof ShulkerBoxBlock) {
            this.safe.add(event.blockPos);
            this.trimSafeList();
        }
    }

    private void trimSafeList() {
        int max = (int)this.safeSize.getValue();

        while (this.safe.size() > max) {
            this.safe.remove(0);
        }
    }

    private ShulkerBoxBlockEntity getBlock() {
        for (BlockEntity entity : BlockUtil.getTileEntities()) {
            if (entity instanceof ShulkerBoxBlockEntity shulker) {
                BlockPos pos = shulker.getPos();
                double dist = MathHelper.sqrt((float)mc.player.squaredDistanceTo(pos.toCenterPos()));
                if (!(dist <= this.safeRange.getValue())
                    && !(dist > this.detectRange.getValue())
                    && (
                        !this.checkSelf.getValue()
                            || !this.safe.contains(pos)
                                && !this.friendSafe.contains(pos)
                                && (AutoRegear.INSTANCE == null || !pos.equals(AutoRegear.INSTANCE.placePos))
                    )
                    && !this.processed.contains(pos)
                    && (this.pendingMinePos == null || !this.pendingMinePos.equals(pos))
                    && (this.dropOpenPos == null || !this.dropOpenPos.equals(pos))) {
                    return shulker;
                }
            }
        }

        return null;
    }

    public enum Mode {
        Mine,
        Drop,
        MineAndDrop,
        Empty
    }
}
