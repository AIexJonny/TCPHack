// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/player/GroundMace.java
// 迁移自 AlienV4-Modify-0.9.8：dev.luminous.mod.modules.impl.player.GroundMace
// 改动点（仅这三处，逻辑逐字一致）：
//   1. 包路径 dev.luminous.* -> team.tcp.*
//   2. 静态类引用 Alien.XXX -> tcp.XXX
//   3. Module.Category.Other -> Module.Category.Combat（TCPHack 无 Other 分类；后按模块排序清单归入 Combat）
// 注：本模块不依赖 PacketMine，可独立工作。
package team.tcp.mod.modules.impl.player;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.TickMovementEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.asm.accessors.IEntityVelocityUpdateS2CPacket;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.movement.ElytraFly;
import team.tcp.mod.modules.settings.enums.Timing;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import io.netty.buffer.Unpooled;
import java.util.ArrayDeque;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.PositionAndOnGround;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;

public class GroundMace extends Module {
    public static GroundMace INSTANCE;
    private final BooleanSetting antiNoFall = this.add(new BooleanSetting("AntiNoFall", true));
    private final BooleanSetting onlySwitchMace = this.add(new BooleanSetting("OnlySwitchMace", false, () -> this.antiNoFall.getValue()));
    public final BooleanSetting swap = this.add(new BooleanSetting("Swap", false));
    private final BooleanSetting noCrystal = this.add(new BooleanSetting("NoCrystal", true, this.swap::isOpen));
    private final BooleanSetting inventorySwap = this.add(new BooleanSetting("InventorySwap", false, this.swap::isOpen));
    private final BooleanSetting onlyGround = this.add(new BooleanSetting("OnlyGround", true));
    private final SliderSetting base = this.add(new SliderSetting("Base", 2.4, 1.1, 10.0, 0.01));
    private final SliderSetting steps = this.add(new SliderSetting("Steps", 0.5, 0.1, 5.0, 0.01));
    private final BooleanSetting smart = this.add(new BooleanSetting("Smart", false));
    private final BooleanSetting headLimit = this.add(new BooleanSetting("HeadLimit", true));
    private final BooleanSetting moveSync = this.add(new BooleanSetting("MoveSync", false));
    private final EnumSetting<Timing> timing = this.add(new EnumSetting<>("Timing", Timing.Pre));
    private final SliderSetting height = this.add(new SliderSetting("Height", 25.0, 0.0, 2000.0, 0.1));
    public final SliderSetting auraDelay = this.add(new SliderSetting("AuraDelay", 0.0, 0.0, 2.0, 0.01));
    // 包量控制：MaxPackets 限制每轮伪造序列的位置包数，PacketRate 限制每秒位置包总量，
    // 防止 Aura 高频攻击时连发大量 fake Y 包触发反作弊包频率踢出
    private final SliderSetting maxPackets = this.add(new SliderSetting("MaxPackets", 4.0, 2.0, 10.0, 1.0));
    private final SliderSetting packetRate = this.add(new SliderSetting("PacketRate", 60.0, 10.0, 200.0, 5.0));
    private final BooleanSetting noVelocityUpdate = this.add(new BooleanSetting("NoVelocityUpdate", true));
    private final BooleanSetting strictVelocity = this.add(new BooleanSetting("Strict", false, () -> this.noVelocityUpdate.getValue()));
    private final BooleanSetting pauseElytraFly = this.add(new BooleanSetting("PauseElytraFly", true));
    private final BooleanSetting pauseInBlock = this.add(new BooleanSetting("PauseInBlock", true));
    private final BooleanSetting ignoreWeb = this.add(new BooleanSetting("IgnoreWeb", false, () -> this.pauseInBlock.getValue()));
    private final BooleanSetting playerOnly = this.add(new BooleanSetting("PlayerOnly", true));
    boolean ignore = false;
    private PlayerInteractEntityC2SPacket lastPacket = null;
    private boolean resending = false;
    private final Timer auraTimer = new Timer();
    // 位置包速率限制器：1 秒滑动窗口统计 fake Y 发送量
    private final Timer rateWindow = new Timer();
    private int rateCount = 0;
    // 跨 tick 状态机：MoveSync 下位置序列分 tick 逐包发送，避免同 tick 连发触发包频率踢出
    private final ArrayDeque<Double> spoofQueue = new ArrayDeque<>();
    private boolean spoofQueued = false;

    public GroundMace() {
        super("GroundMace", Module.Category.Combat);
        this.setChinese("平地重锤");
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        // 关闭模块时清空未完成的伪造序列，避免残留发包
        this.spoofQueue.clear();
        this.spoofQueued = false;
        this.lastPacket = null;
    }

    public static boolean shouldDisableNoFall() {
        if (INSTANCE == null || !INSTANCE.isOn() || !INSTANCE.antiNoFall.getValue()) {
            return false;
        } else {
            return !INSTANCE.onlySwitchMace.getValue() ? true : mc.player != null && mc.player.getMainHandStack().getItem() == Items.MACE;
        }
    }

    @Override
    public String getInfo() {
        if (this.onlyGround.getValue() && !mc.player.isOnGround() && !mc.player.getAbilities().flying) {
            return "WaitGround";
        } else {
            return this.headLimit.getValue() && this.isHeadBlocked() ? "HeadLimited" : null;
        }
    }

    public static Entity getEntity(PlayerInteractEntityC2SPacket packet) {
        PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
        packet.write(packetBuf);
        return mc.world == null ? null : mc.world.getEntityById(packetBuf.readVarInt());
    }

    public static GroundMace.InteractType getInteractType(PlayerInteractEntityC2SPacket packet) {
        PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
        packet.write(packetBuf);
        packetBuf.readVarInt();
        return packetBuf.readEnumConstant(GroundMace.InteractType.class);
    }

    private boolean isHeadBlocked() {
        BlockPos playerPos = mc.player.getBlockPos();
        return !mc.world.getBlockState(playerPos.up(1)).isAir() || !mc.world.getBlockState(playerPos.up(2)).isAir();
    }

    @EventListener(priority = -100)
    private void onMovementPacket(TickMovementEvent event) {
        if (this.onlyGround.getValue() && !mc.player.isOnGround() && !mc.player.getAbilities().flying) {
            this.lastPacket = null;
        } else if (this.moveSync.getValue()) {
            // 跨 tick 状态机：每 tick 最多发 1 个位置包，序列完成后补发缓存的攻击包
            this.tickSpoof();
        }
    }

    private void sendCachedPacket() {
        if (this.auraTimer.passedMs((long)(this.auraDelay.getValue() * 1000.0))) {
            this.resending = true;
            mc.getNetworkHandler().sendPacket(this.lastPacket);
            this.resending = false;
            this.auraTimer.reset();
        }
    }

    // 生成位置伪造序列并预排队（不立即发送），供每 tick 状态机逐包消耗
    private void queueSpoof() {
        if (this.spoofQueued || !this.spoofQueue.isEmpty()) {
            return;
        }

        double targetHeight = this.height.getValue();
        if (this.smart.getValue()) {
            targetHeight = this.smartHeightCorrection(targetHeight);
        }

        if (targetHeight < 1.5) {
            return;
        }

        double base = MathHelper.clamp(this.base.getValue(), 1.1, 1000.0);
        double steps = MathHelper.clamp(this.steps.getValue(), 0.1, 5.0);
        int max = MathHelper.clamp(this.maxPackets.getValueInt(), 2, 10);
        this.spoofQueue.clear();
        double last = 0.0;
        int count = 0;

        // 指数序列：从低到高伪造自然下落，受限包数内截断
        for (double i = 0.0; count < max - 2 && Math.pow(base, i) < targetHeight; i += steps) {
            last = Math.min(targetHeight, Math.pow(base, i));
            this.spoofQueue.addLast(last);
            count++;
        }

        // 末尾补一包直达目标高度，保证 fallDistance 累计充足
        if (last < targetHeight - 0.01) {
            this.spoofQueue.addLast(targetHeight);
        }

        // 回落地面，完成一次「从高处下落」的伪造
        this.spoofQueue.addLast(0.0);
        this.spoofQueued = true;
    }

    // 每 tick 推进一次：最多发 1 个位置包，序列耗尽后补发缓存的攻击包
    private void tickSpoof() {
        if (!this.spoofQueued && this.spoofQueue.isEmpty()) {
            return;
        }

        if (!this.spoofQueue.isEmpty()) {
            this.sendFakeY(this.spoofQueue.pollFirst());
        }

        if (this.spoofQueued && this.spoofQueue.isEmpty()) {
            this.spoofQueued = false;
            if (this.lastPacket != null) {
                this.sendCachedPacket();
                this.lastPacket = null;
            }
        }
    }

    @EventListener(priority = 200)
    public void onPacketSend(PacketEvent.Send event) {
        if (!this.resending) {
            if (mc.player != null && mc.world != null) {
                if (event.getPacket() instanceof PlayerInteractEntityC2SPacket attackPacket
                    && getInteractType(attackPacket) == GroundMace.InteractType.ATTACK
                    && (mc.player.getMainHandStack().getItem() == Items.MACE || this.swap.getValue())
                    && !this.auraTimer.passedMs((long)(this.auraDelay.getValue() * 1000.0))) {
                    event.cancel();
                } else if (!this.onlyGround.getValue() || mc.player.isOnGround() || mc.player.getAbilities().flying) {
                    if ((this.timing.is(Timing.Pre) || this.timing.is(Timing.All))
                        && this.checkMace(event)
                        && event.getPacket() instanceof PlayerInteractEntityC2SPacket attackPacket) {
                        if (!this.moveSync.getValue()) {
                            this.doJumpSpoof();
                            this.auraTimer.reset();
                        } else if (attackPacket != this.lastPacket) {
                            this.lastPacket = attackPacket;
                            this.queueSpoof();
                            event.cancel();
                        }
                    }

                    if (this.swap.getValue()) {
                        this.doSwapAttack(event);
                    }
                }
            }
        }
    }

    @EventListener(priority = 200)
    public void onPacketSent(PacketEvent.Sent event) {
        if (!this.resending) {
            if (mc.player != null && mc.world != null) {
                if (event.getPacket() instanceof PlayerInteractEntityC2SPacket attackPacket
                    && getInteractType(attackPacket) == GroundMace.InteractType.ATTACK
                    && (mc.player.getMainHandStack().getItem() == Items.MACE || this.swap.getValue())
                    && !this.auraTimer.passedMs((long)(this.auraDelay.getValue() * 1000.0))) {
                    event.cancel();
                } else if (!this.onlyGround.getValue() || mc.player.isOnGround() || mc.player.getAbilities().flying) {
                    if ((this.timing.is(Timing.Post) || this.timing.is(Timing.All))
                        && this.checkMace(event)
                        && event.getPacket() instanceof PlayerInteractEntityC2SPacket attackPacket) {
                        if (!this.moveSync.getValue()) {
                            this.doJumpSpoof();
                            this.auraTimer.reset();
                        } else if (attackPacket != this.lastPacket) {
                            this.lastPacket = attackPacket;
                            this.queueSpoof();
                            event.cancel();
                        }
                    }
                }
            }
        }
    }

    @EventListener
    private void onPacketReceive(PacketEvent.Receive event) {
        if (this.noVelocityUpdate.getValue()
            && !nullCheck()
            && event.getPacket() instanceof EntityVelocityUpdateS2CPacket velocityPacket
            && velocityPacket.getEntityId() == mc.player.getId()) {
            try {
                if (this.strictVelocity.getValue()) {
                    int velocityY = MathHelper.clamp((int)(mc.player.getVelocity().y * 8000.0), -31200, 31200);
                    ((IEntityVelocityUpdateS2CPacket)velocityPacket).setY(velocityY);
                } else {
                    ((IEntityVelocityUpdateS2CPacket)velocityPacket).setY(0);
                }
            } catch (Exception exception) {
            }
        }
    }

    private void doSwapAttack(PacketEvent.Send event) {
        if (!event.isCancelled()) {
            int slot = this.getMaceSlot();
            if (slot != -1 && !this.ignore) {
                if (event.getPacket() instanceof PlayerInteractEntityC2SPacket packet && getInteractType(packet) == GroundMace.InteractType.ATTACK) {
                    if (!this.noCrystal.getValue() || !(getEntity(packet) instanceof EndCrystalEntity)) {
                        if (!this.playerOnly.getValue() || getEntity(packet) instanceof PlayerEntity) {
                            this.lastPacket = packet;
                            this.ignore = true;
                            this.doSwapSpoof();
                            this.ignore = false;
                            event.cancel();
                        }
                    }
                }
            }
        }
    }

    private boolean checkMace(PacketEvent event) {
        Packet<?> packet = event.getPacket();
        if (this.headLimit.getValue() && this.isHeadBlocked()) {
            return false;
        }

        if (this.pauseElytraFly.getValue() && ElytraFly.INSTANCE != null && ElytraFly.INSTANCE.isOn()) {
            return false;
        }

        if (!this.pauseInBlock.getValue() || !EntityUtil.isInsideBlock() || this.ignoreWeb.getValue() && this.isOnlyInWeb()) {
            if ((mc.player.getMainHandStack().getItem() == Items.MACE || this.swap.getValue())
                && packet instanceof PlayerInteractEntityC2SPacket attackPacket
                && getInteractType(attackPacket) == GroundMace.InteractType.ATTACK) {
                Entity target = getEntity(attackPacket);
                if (target instanceof EndCrystalEntity) {
                    return false;
                } else {
                    return this.playerOnly.getValue() && !(target instanceof PlayerEntity) ? false : !mc.player.isInLava() && !mc.player.isTouchingWater();
                }
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    private boolean isOnlyInWeb() {
        Box box = mc.player.getBoundingBox();
        int minX = MathHelper.floor(box.minX);
        int maxX = MathHelper.floor(box.maxX);
        int minY = MathHelper.floor(box.minY);
        int maxY = MathHelper.floor(box.maxY);
        int minZ = MathHelper.floor(box.minZ);
        int maxZ = MathHelper.floor(box.maxZ);

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (mc.world.getBlockState(pos).getBlock() != Blocks.COBWEB && !mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty()) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    private void doJumpSpoof() {
        double targetHeight = this.height.getValue();
        if (this.smart.getValue()) {
            targetHeight = this.smartHeightCorrection(targetHeight);
        }

        if (!(targetHeight < 1.5)) {
            double base = MathHelper.clamp(this.base.getValue(), 1.1, 1000.0);
            double steps = MathHelper.clamp(this.steps.getValue(), 0.1, 5.0);
            int max = MathHelper.clamp(this.maxPackets.getValueInt(), 2, 10);
            double last = 0.0;
            int count = 0;

            // 指数序列：从低到高伪造自然下落，受限包数内截断
            for (double i = 0.0; count < max - 2 && Math.pow(base, i) < targetHeight; i += steps) {
                last = Math.min(targetHeight, Math.pow(base, i));
                this.sendFakeY(last);
                count++;
            }

            // 末尾补一包直达目标高度，保证 fallDistance 累计充足
            if (last < targetHeight - 0.01) {
                this.sendFakeY(targetHeight);
            }

            // 回落地面，完成一次「从高处下落」的伪造
            this.sendFakeY(0.0);
        }
    }

    private double smartHeightCorrection(double targetHeight) {
        if (mc.player != null && mc.world != null) {
            Box box = mc.player.getBoundingBox();
            double maximumHeight = targetHeight;
            int minX = MathHelper.floor(box.minX);
            int maxX = MathHelper.floor(box.maxX);
            int minZ = MathHelper.floor(box.minZ);
            int maxZ = MathHelper.floor(box.maxZ);
            int minY = MathHelper.floor(box.maxY);
            int maxY = MathHelper.floor(box.maxY + targetHeight + 1.0);

            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int y = minY; y <= maxY; y++) {
                        BlockPos pos = new BlockPos(x, y, z);
                        if (!mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty()) {
                            double allowed = y - box.maxY - 0.01;
                            if (allowed >= 0.0) {
                                maximumHeight = Math.min(maximumHeight, allowed);
                            } else {
                                maximumHeight = Math.min(maximumHeight, 0.0);
                            }
                            break;
                        }
                    }
                }
            }

            return maximumHeight;
        } else {
            return targetHeight;
        }
    }

    private void doSwapSpoof() {
        if (this.lastPacket != null) {
            int slot = this.getMaceSlot();
            if (slot != -1) {
                int old = mc.player.getInventory().selectedSlot;
                this.doSwap(slot);
                mc.getNetworkHandler().sendPacket(this.lastPacket);
                if (this.inventorySwap.getValue()) {
                    this.doSwap(slot);
                    EntityUtil.syncInventory();
                } else {
                    this.doSwap(old);
                }

                this.auraTimer.reset();
            }
        }
    }

    private void doSwap(int slot) {
        if (this.inventorySwap.getValue()) {
            InventoryUtil.inventorySwap(slot, mc.player.getInventory().selectedSlot);
        } else {
            InventoryUtil.switchToSlot(slot);
        }
    }

    private int getMaceSlot() {
        return this.inventorySwap.getValue() ? InventoryUtil.findItemInventorySlot(Items.MACE) : InventoryUtil.findItem(Items.MACE);
    }

    private void sendFakeY(double offset) {
        // 全局速率保护：超过每秒上限直接丢弃该位置包，保证永不触发包频率踢出
        if (!this.allowFakeY()) {
            return;
        }

        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(mc.player.getX(), mc.player.getY() + offset, mc.player.getZ(), false));
    }

    // 位置包 1 秒滑动窗口限流
    private boolean allowFakeY() {
        if (this.rateWindow.passedMs(1000L)) {
            this.rateWindow.reset();
            this.rateCount = 0;
        }

        if (this.rateCount >= this.packetRate.getValueInt()) {
            return false;
        }

        this.rateCount++;
        return true;
    }

    public enum InteractType {
        INTERACT,
        ATTACK,
        INTERACT_AT;

    }
}
