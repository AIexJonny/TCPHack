// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\player\LagSpoof.java
/*
 * 迁移自 AlienV4 (dev.luminous.mod.modules.impl.player.LagSpoof)
 * 重命名：Alien -> tcp；Alien.TIMER -> tcp.TIMER；Alien.FRIEND -> tcp.FRIEND
 * 可读性整理：反编译生成的 flag42/flag183/value155/count186/player2/helper728/helper73/map30
 *            更名为语义化字段（lagging/timerActive/lastY/smartTargetId/target/attackTimer/smartTimer/lastYDiff）
 * 依赖确认：ClientTickEvent(Event.isPost)、PacketEvent.Receive、tcp.TIMER(TimerManager.set/reset)、
 *          InventoryUtil.switchToSlot/findItem、BlockPosX、EnumSetting、SliderSetting、BooleanSetting、Timer
 */
package team.tcp.mod.modules.impl.player;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;

/**
 * LagSpoof：下落过程中发送虚假位置包，欺骗服务端下落距离判定，用于重锤（Mace）连击。
 * 支持多种 Lag 模式、Smart 自动换位、FastMode 计时器/速度加成。
 */
public class LagSpoof extends Module {
    public static LagSpoof INSTANCE;
    private final SliderSetting minFallHeight = this.add(new SliderSetting("MinFallHeight", 3.0, 1.0, 15.0, 0.1));
    private final SliderSetting activeHRange = this.add(new SliderSetting("ActiveHRange", 20.0, 1.0, 50.0, 0.5));
    private final SliderSetting switchRange = this.add(new SliderSetting("SwitchRange", 8.0, 1.0, 20.0, 0.5));
    private final SliderSetting attackRange = this.add(new SliderSetting("AttackRange", 6.0, 1.0, 15.0, 0.1));
    private final SliderSetting attackAPS = this.add(new SliderSetting("AttackAPS", 12.0, 1.0, 20.0, 1.0));
    private final BooleanSetting alwaysLag = this.add(new BooleanSetting("AlwaysLag", true));
    private final BooleanSetting lagOnHit = this.add(new BooleanSetting("LagOnHit", true));
    private final SliderSetting landDistance = this.add(new SliderSetting("LandDistance", 2.5, 1.0, 5.0, 0.1));
    private final EnumSetting<LagMode> lagMode = this.add(new EnumSetting<>("LagMode", LagMode.Fly));
    private final SliderSetting smartXZ = this.add(new SliderSetting("SmartXZ", 3.0, 0.0, 10.0, 0.1));
    private final SliderSetting smartUp = this.add(new SliderSetting("SmartUp", 3.0, 0.0, 10.0, 0.1));
    private final SliderSetting smartDown = this.add(new SliderSetting("SmartDown", 3.0, 0.0, 10.0, 0.1));
    private final SliderSetting smartDist = this.add(new SliderSetting("SmartDist", 2.0, 0.0, 10.0, 0.1));
    private final EnumSetting<FastMode> fastMode = this.add(new EnumSetting<>("FastMode", FastMode.Timer));
    private final BooleanSetting smart = this.add(new BooleanSetting("Smart", false));
    private final SliderSetting timerMultiplier = this.add(new SliderSetting("TimerMultiplier", 1.5, 1.0, 10.0, 0.1));
    private final SliderSetting smartH = this.add(new SliderSetting("SmartH", 5.0, 0.0, 20.0, 0.1));
    private final SliderSetting smartV = this.add(new SliderSetting("SmartV", 2.0, 0.0, 20.0, 0.1));
    private final SliderSetting velocitySpeed = this.add(new SliderSetting("VelocitySpeed", 0.62, 0.1, 10.0, 0.01));
    private final BooleanSetting smartLag = this.add(new BooleanSetting("SmartLag", false));
    private final SliderSetting smartDelay = this.add(new SliderSetting("SmartDelay", 100.0, 0.0, 1000.0, 10.0));
    private final BooleanSetting antiNoFall = this.add(new BooleanSetting("AntiNoFall", false));

    private boolean lagging;
    private boolean timerActive;
    private boolean smartWaiting;
    private double lastY;
    private int smartTargetId = -1;
    private PlayerEntity target;
    private final Timer attackTimer = new Timer();
    private final Timer smartTimer = new Timer();
    private final Map<Integer, Double> lastYDiff = new HashMap<>();
    private int lastSlot = -1;

    public LagSpoof() {
        super("LagSpoof", Module.Category.Player);
        INSTANCE = this;
        this.setChinese("延迟伪装");
    }

    public static boolean shouldDisableNoFall() {
        return INSTANCE != null && INSTANCE.isOn() && INSTANCE.antiNoFall.getValue();
    }

    @Override
    public void onEnable() {
        if (nullCheck()) {
            return;
        }
        this.lastY = mc.player.getY();
        this.lastYDiff.clear();
        this.smartWaiting = false;
        this.smartTargetId = -1;
        this.lagging = false;
        this.timerActive = false;
        this.attackTimer.reset();
        this.smartTimer.reset();
        this.lastSlot = mc.player.getInventory().selectedSlot;
    }

    @Override
    public void onDisable() {
        this.resetState();
        if (this.timerActive) {
            tcp.TIMER.reset();
            this.timerActive = false;
        }
        if (mc.player != null && this.lastSlot != -1 && mc.player.getInventory().selectedSlot != this.lastSlot) {
            InventoryUtil.switchToSlot(this.lastSlot);
        }
        this.lastSlot = -1;
    }

    private void resetState() {
        this.lagging = false;
        this.target = null;
    }

    @EventListener
    public void onPacketReceive(PacketEvent.Receive event) {
        if (nullCheck()) {
            return;
        }
        if (!this.lagOnHit.getValue()) {
            return;
        }
        if (event.getPacket() instanceof EntityDamageS2CPacket packet) {
            if (packet.entityId() != (this.target != null ? this.target.getId() : -1)) {
                return;
            }
            boolean causedByMe = packet.sourceCauseId() == mc.player.getId() || packet.sourceDirectId() == mc.player.getId();
            if (causedByMe && !this.lagging && mc.player.fallDistance >= this.minFallHeight.getValue()) {
                this.performLag();
                this.lagging = true;
            }
        }
    }

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (nullCheck() || event.isPost()) {
            return;
        }
        this.handleFastMode();
        this.handleSmartLag();
        double currentY = mc.player.getY();
        if (currentY > this.lastY || mc.player.isOnGround()) {
            this.lagging = false;
        }
        this.lastY = currentY;
        if (mc.player.isOnGround()) {
            this.resetAttackState();
            return;
        }
        this.target = this.findTarget();
        if (this.target == null) {
            this.resetAttackState();
            this.handleAlwaysLag();
            return;
        }
        boolean fallEnough = mc.player.fallDistance >= this.minFallHeight.getValue();
        double dist = mc.player.distanceTo(this.target);
        if (fallEnough && dist <= this.switchRange.getValue()) {
            int maceSlot = InventoryUtil.findItem(Items.MACE);
            if (maceSlot != -1) {
                if (mc.player.getInventory().selectedSlot != maceSlot) {
                    this.lastSlot = mc.player.getInventory().selectedSlot;
                    InventoryUtil.switchToSlot(maceSlot);
                }
                if (dist <= this.attackRange.getValue() && this.attackTimer.passedMs(1000.0 / this.attackAPS.getValue())) {
                    mc.interactionManager.attackEntity(mc.player, this.target);
                    this.attackTimer.reset();
                }
            }
        } else {
            this.resetAttackState();
        }
        this.handleAlwaysLag();
    }

    private void resetAttackState() {
        if (this.lastSlot != -1 && mc.player.getInventory().selectedSlot != this.lastSlot) {
            InventoryUtil.switchToSlot(this.lastSlot);
            this.lastSlot = -1;
        }
        this.target = null;
    }

    private void handleAlwaysLag() {
        if (!this.alwaysLag.getValue() || this.lagging) {
            return;
        }
        if (mc.player.fallDistance < this.minFallHeight.getValue()) {
            return;
        }
        if (this.isNearGround(this.landDistance.getValue())) {
            this.performLag();
            this.lagging = true;
        }
    }

    private boolean isNearGround(double maxDist) {
        BlockPos feet = mc.player.getBlockPos();
        int checks = (int) Math.ceil(maxDist) + 1;
        for (int i = 1; i <= checks; i++) {
            BlockPos pos = feet.down(i);
            VoxelShape shape = mc.world.getBlockState(pos).getCollisionShape(mc.world, pos);
            boolean solid = !shape.isEmpty();
            boolean liquid = !mc.world.getBlockState(pos).getFluidState().isEmpty();
            if (!solid && !liquid) {
                continue;
            }
            double surfaceY = solid ? pos.getY() + shape.getMax(Direction.Axis.Y) : pos.getY() + mc.world.getBlockState(pos).getFluidState().getHeight(mc.world, pos);
            double dist = mc.player.getY() - surfaceY;
            if (dist <= maxDist && dist >= 0.0) {
                return true;
            }
        }
        return false;
    }

    private void performLag() {
        switch (this.lagMode.getValue()) {
            case Smart -> this.smartLagPosition();
            case Invalid -> {
                for (int i = 0; i < 20; i++) {
                    this.sendPos(mc.player.getX(), mc.player.getY() + 1337.0, mc.player.getZ(), false);
                }
            }
            case TrollHack -> this.sendPos(mc.player.getX(), mc.player.getY() + 2.3400880035762786, mc.player.getZ(), false);
            case ToVoid -> this.sendPos(mc.player.getX(), -70.0, mc.player.getZ(), false);
            case ToVoid2 -> this.sendPos(mc.player.getX(), -7.0, mc.player.getZ(), false);
            case Normal -> this.sendPos(mc.player.getX(), mc.player.getY() + 1.9, mc.player.getZ(), false);
            case Rotation -> {
                this.sendLook(-180.0F, -90.0F);
                this.sendLook(180.0F, 90.0F);
            }
            case Fly -> {
                this.sendPos(mc.player.getX(), mc.player.getY() + 1.16610926093821, mc.player.getZ(), false);
                this.sendPos(mc.player.getX(), mc.player.getY() + 1.170005801788139, mc.player.getZ(), false);
                this.sendPos(mc.player.getX(), mc.player.getY() + 1.2426308013947485, mc.player.getZ(), false);
                this.sendPos(mc.player.getX(), mc.player.getY() + 2.3400880035762786, mc.player.getZ(), false);
                this.sendPos(mc.player.getX(), mc.player.getY() + 2.640088003576279, mc.player.getZ(), false);
            }
            case Glide -> {
                this.sendPos(mc.player.getX(), mc.player.getY() + 1.1001, mc.player.getZ(), false);
                this.sendPos(mc.player.getX(), mc.player.getY() + 1.0605, mc.player.getZ(), false);
                this.sendPos(mc.player.getX(), mc.player.getY() + 1.0802, mc.player.getZ(), false);
                this.sendPos(mc.player.getX(), mc.player.getY() + 1.1127, mc.player.getZ(), false);
            }
        }
    }

    private void smartLagPosition() {
        double bestDist = Double.MAX_VALUE;
        BlockPos bestPos = null;
        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();
        for (double dx = x - this.smartXZ.getValue(); dx < x + this.smartXZ.getValue(); dx++) {
            for (double dz = z - this.smartXZ.getValue(); dz < z + this.smartXZ.getValue(); dz++) {
                for (double dy = y - this.smartDown.getValue(); dy < y + this.smartUp.getValue(); dy++) {
                    BlockPos pos = BlockPos.ofFloored(dx, dy, dz);
                    if (this.isAir(pos) && this.isAir(pos.up())) {
                        double dist = mc.player.squaredDistanceTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                        if (dist > this.smartDist.getValue() * this.smartDist.getValue() && dist < bestDist) {
                            bestDist = dist;
                            bestPos = pos;
                        }
                    }
                }
            }
        }
        if (bestPos != null) {
            this.sendPos(bestPos.getX() + 0.5, bestPos.getY(), bestPos.getZ() + 0.5, false);
        }
    }

    private void sendPos(double x, double y, double z, boolean onGround) {
        if (mc.getNetworkHandler() != null) {
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(x, y, z, onGround));
        }
    }

    private void sendLook(float yaw, float pitch) {
        if (mc.getNetworkHandler() != null) {
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(yaw, pitch, false));
        }
    }

    private void handleSmartLag() {
        if (!this.smartLag.getValue()) {
            this.smartWaiting = false;
            this.smartTargetId = -1;
            this.lastYDiff.clear();
            return;
        }
        if (!this.smartWaiting) {
            List<Integer> currentIds = new ArrayList<>();
            for (PlayerEntity player : mc.world.getPlayers()) {
                if (!this.isValidTarget(player)) {
                    continue;
                }
                int id = player.getId();
                currentIds.add(id);
                double currentDiff = player.getY() - mc.player.getY();
                Double prevDiff = this.lastYDiff.put(id, currentDiff);
                if (prevDiff != null && prevDiff < 0.0 && currentDiff > 0.0) {
                    this.smartWaiting = true;
                    this.smartTargetId = id;
                    this.smartTimer.reset();
                }
            }
            this.lastYDiff.keySet().removeIf(idx -> !currentIds.contains(idx));
            return;
        }
        Entity smartTarget = mc.world.getEntityById(this.smartTargetId);
        if (!(smartTarget instanceof PlayerEntity player) || !this.isValidTarget(player)) {
            this.smartWaiting = false;
            this.smartTargetId = -1;
            return;
        }
        if (this.smartTimer.passedMs(this.smartDelay.getValue())) {
            this.performLag();
            this.lagging = true;
            this.smartWaiting = false;
            this.smartTargetId = -1;
        }
    }

    private void handleFastMode() {
        boolean applyTimer = false;
        switch (this.fastMode.getValue()) {
            case Timer -> applyTimer = this.shouldTimer();
            case Velocity -> this.applyVelocity();
            case Both -> {
                applyTimer = this.shouldTimer();
                this.applyVelocity();
            }
            case None -> this.resetTimer();
        }
        if (applyTimer) {
            if (!this.timerActive) {
                tcp.TIMER.set(this.timerMultiplier.getValueFloat());
                this.timerActive = true;
            }
        } else {
            this.resetTimer();
        }
    }

    private boolean shouldTimer() {
        if (mc.player == null || this.hasElytra()) {
            return false;
        }
        if (mc.player.getVelocity().y >= 0.0) {
            return false;
        }
        return !this.smart.getValue() || this.nearbyEnemyWithinSmartRange();
    }

    private void applyVelocity() {
        if (mc.player == null) {
            return;
        }
        double speed = this.velocitySpeed.getValue();
        if (mc.player.isOnGround()) {
            mc.player.setVelocity(mc.player.getVelocity().x, mc.player.getVelocity().y - speed, mc.player.getVelocity().z);
        } else if (mc.player.getVelocity().y < 0.0) {
            mc.player.setVelocity(mc.player.getVelocity().x, mc.player.getVelocity().y - speed * 0.3, mc.player.getVelocity().z);
        }
    }

    private void resetTimer() {
        if (this.timerActive) {
            tcp.TIMER.reset();
            this.timerActive = false;
        }
    }

    private boolean nearbyEnemyWithinSmartRange() {
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (!this.isValidTarget(player)) {
                continue;
            }
            double hDist = this.horizontalDist(player);
            double vDiff = mc.player.getY() - player.getY();
            if (hDist < this.smartH.getValue() && vDiff > 0.0 && vDiff <= this.smartV.getValue()) {
                return true;
            }
        }
        return false;
    }

    private PlayerEntity findTarget() {
        PlayerEntity closest = null;
        double minDist = Double.MAX_VALUE;
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (this.isValidTarget(player) && !(this.horizontalDist(player) > this.activeHRange.getValue())) {
                double dist = mc.player.distanceTo(player);
                if (dist < minDist) {
                    minDist = dist;
                    closest = player;
                }
            }
        }
        return closest;
    }

    private boolean isValidTarget(PlayerEntity player) {
        if (player == mc.player) {
            return false;
        }
        return player.isAlive() && !player.isSpectator() && !tcp.FRIEND.isFriend(player);
    }

    private double horizontalDist(PlayerEntity player) {
        double dx = mc.player.getX() - player.getX();
        double dz = mc.player.getZ() - player.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    private boolean hasElytra() {
        return mc.player.getEquippedStack(EquipmentSlot.CHEST).isOf(Items.ELYTRA);
    }

    private boolean isAir(BlockPos pos) {
        return mc.world.getBlockState(pos).isAir();
    }

    public enum FastMode {
        Timer,
        Velocity,
        Both,
        None
    }

    public enum LagMode {
        Smart,
        Invalid,
        TrollHack,
        ToVoid,
        ToVoid2,
        Normal,
        Rotation,
        Fly,
        Glide
    }
}
