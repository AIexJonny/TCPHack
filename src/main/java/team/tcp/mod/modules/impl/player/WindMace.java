// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/player/WindMace.java
// 迁移自 AlienV4-Modify-0.9.8：dev.luminous.mod.modules.impl.player.WindMace
// 改动点（仅这三处，逻辑逐字一致）：
//   1. 包路径 dev.luminous.* -> team.tcp.*
//   2. 静态类引用 Alien.XXX -> tcp.XXX
//   3. Module.Category.Other -> Module.Category.Combat（TCPHack 无 Other 分类；后按模块排序清单归入 Combat）
// 注：本模块不依赖 PacketMine，可独立工作。
package team.tcp.mod.modules.impl.player;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.RotationEvent;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.world.BlockPosX;
import team.tcp.asm.accessors.IPlayerMoveC2SPacket;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.movement.ElytraFly;
import team.tcp.mod.modules.impl.movement.Velocity;
import team.tcp.mod.modules.settings.enums.SwingSide;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.PositionAndOnGround;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

public class WindMace extends Module {
    private static WindMace INSTANCE;
    private final BooleanSetting maceOnly = this.add(new BooleanSetting("MaceOnly", false));
    private final BooleanSetting onlyGround = this.add(new BooleanSetting("OnlyGround", true));
    private final BooleanSetting groundSpoof = this.add(new BooleanSetting("GroundSpoof", true));
    private final SliderSetting tickUntilFly = this.add(new SliderSetting("TickUntilFly", 50.0, 0.0, 1000.0, 1.0));
    private final SliderSetting c03Delay = this.add(new SliderSetting("C03Delay", 80.0, 0.0, 1000.0, 1.0));
    private final SliderSetting attackDelay = this.add(new SliderSetting("AttackDelay", 80.0, 0.0, 1000.0, 1.0));
    private final SliderSetting lagHeight = this.add(new SliderSetting("LagHeight", 4.0, 0.0, 10.0, 0.1));
    private final SliderSetting loopDelay = this.add(new SliderSetting("LoopDelay", 400.0, 0.0, 3000.0, 10.0));
    private final SliderSetting attackRange = this.add(new SliderSetting("AttackRange", 6.0, 1.0, 10.0, 0.1));
    private final BooleanSetting inventorySwap = this.add(new BooleanSetting("InventorySwap", false));
    private final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", true));
    private final BooleanSetting yawStep = this.add(new BooleanSetting("YawStep", false, this.rotate::getValue));
    private final BooleanSetting whenElytra = this.add(new BooleanSetting("FallFlying", true, () -> this.rotate.getValue() && this.yawStep.getValue()));
    private final SliderSetting steps = this.add(new SliderSetting("Steps", 0.05, 0.0, 1.0, 0.01, () -> this.rotate.getValue() && this.yawStep.getValue()));
    private final BooleanSetting checkFov = this.add(new BooleanSetting("OnlyLooking", true, () -> this.rotate.getValue() && this.yawStep.getValue()));
    private final SliderSetting fov = this.add(
        new SliderSetting("Fov", 20.0, 0.0, 360.0, 0.1, () -> this.rotate.getValue() && this.yawStep.getValue() && this.checkFov.getValue())
    );
    private final SliderSetting priority = this.add(new SliderSetting("Priority", 10, 0, 100, () -> this.rotate.getValue() && this.yawStep.getValue()));
    private int phase = 0;
    private final Timer timer = new Timer();
    private boolean windChargeThrown = false;
    private boolean fakeHeightSent = false;
    private PlayerEntity targetPlayer = null;
    private int originalSlot = -1;
    private final ThreadLocal<Boolean> sendingSelf = ThreadLocal.withInitial(() -> false);
    public Vec3d directionVec = null;

    public WindMace() {
        super("WindMace", Module.Category.Combat);
        this.setChinese("风弹重锤");
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        if (nullCheck()) {
            this.disable();
        } else {
            this.originalSlot = mc.player.getInventory().selectedSlot;
            this.phase = 0;
            this.timer.reset();
            this.windChargeThrown = false;
            this.fakeHeightSent = false;
            this.targetPlayer = null;
        }
    }

    @Override
    public void onDisable() {
        if (!nullCheck()) {
            if (this.originalSlot != -1 && mc.player.getInventory().selectedSlot != this.originalSlot) {
                InventoryUtil.switchToSlot(this.originalSlot);
            }

            this.phase = 0;
            this.targetPlayer = null;
        }
    }

    @Override
    public String getInfo() {
        return this.phase == 1 ? "Active" : "Idle";
    }

    @EventListener(priority = 200)
    public void onPacketSend(PacketEvent.Send event) {
        if (!nullCheck()) {
            if (!this.sendingSelf.get()) {
                if (this.groundSpoof.getValue() && event.getPacket() instanceof PlayerMoveC2SPacket packet && packet.isOnGround()) {
                    ((IPlayerMoveC2SPacket)packet).setOnGround(false);
                }
            }
        }
    }

    @EventListener
    public void onRotate(RotationEvent event) {
        if (this.targetPlayer != null && this.rotate.getValue() && this.shouldYawStep()) {
            this.directionVec = this.getAttackVec(this.targetPlayer);
            event.setTarget(this.directionVec, this.steps.getValueFloat(), this.priority.getValueFloat());
        }
    }

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (!nullCheck() && !event.isPost()) {
            if (!this.onlyGround.getValue() || this.checkGroundCondition()) {
                if (!this.maceOnly.getValue() || mc.player.getMainHandStack().getItem() == Items.MACE) {
                    this.targetPlayer = this.findTargetPlayer();
                    if (this.phase == 0) {
                        if (this.targetPlayer == null) {
                            return;
                        }

                        if (!this.timer.passedMs(this.loopDelay.getValueInt())) {
                            return;
                        }

                        this.throwWindCharge();
                        this.phase = 1;
                        this.windChargeThrown = false;
                        this.fakeHeightSent = false;
                        this.timer.reset();
                    } else if (this.phase == 1) {
                        this.handlePhase1();
                    }
                }
            }
        }
    }

    private void handlePhase1() {
        if (!this.windChargeThrown && this.timer.passedMs(this.tickUntilFly.getValueInt())) {
            this.throwWindCharge();
            this.windChargeThrown = true;
        }

        if (!this.fakeHeightSent && this.timer.passedMs(this.c03Delay.getValueInt())) {
            this.sendFakeHeightPacket();
            this.fakeHeightSent = true;
        }

        if (this.timer.passedMs(this.attackDelay.getValueInt())) {
            this.executeAttack();
            this.phase = 0;
            this.timer.reset();
        }
    }

    private void throwWindCharge() {
        int windChargeSlot = this.findItemSlot(Items.WIND_CHARGE);
        if (windChargeSlot != -1) {
            int oldSlot = mc.player.getInventory().selectedSlot;
            if (mc.player.getMainHandStack().getItem() != Items.WIND_CHARGE) {
                this.sendingSelf.set(true);

                try {
                    if (this.inventorySwap.getValue()) {
                        InventoryUtil.inventorySwap(windChargeSlot, oldSlot);
                    } else {
                        mc.player.getInventory().selectedSlot = windChargeSlot;
                        mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(windChargeSlot));
                    }

                    float yaw = mc.player.getYaw();
                    float pitch = 90.0F;
                    sendSequencedPacket(id -> new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, id, yaw, pitch));
                    EntityUtil.swingHand(Hand.MAIN_HAND, SwingSide.All);
                    if (this.inventorySwap.getValue()) {
                        InventoryUtil.inventorySwap(windChargeSlot, oldSlot);
                    } else {
                        mc.player.getInventory().selectedSlot = oldSlot;
                        mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(oldSlot));
                    }
                } finally {
                    this.sendingSelf.set(false);
                }
            } else {
                this.sendingSelf.set(true);

                try {
                    float yaw = mc.player.getYaw();
                    float pitch = 90.0F;
                    sendSequencedPacket(id -> new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, id, yaw, pitch));
                    EntityUtil.swingHand(Hand.MAIN_HAND, SwingSide.All);
                } finally {
                    this.sendingSelf.set(false);
                }
            }
        }
    }

    private void sendFakeHeightPacket() {
        if (mc.getNetworkHandler() != null) {
            this.sendingSelf.set(true);

            try {
                double fakeY = mc.player.getY() + this.lagHeight.getValue();
                mc.getNetworkHandler().sendPacket(new PositionAndOnGround(mc.player.getX(), fakeY, mc.player.getZ(), false));
            } finally {
                this.sendingSelf.set(false);
            }
        }
    }

    private void executeAttack() {
        if (this.targetPlayer != null && this.targetPlayer.isAlive()) {
            if (!(mc.player.distanceTo(this.targetPlayer) > this.attackRange.getValue())) {
                if (this.rotate.getValue()) {
                    Vec3d hitVec = this.getAttackVec(this.targetPlayer);
                    if (!this.faceVector(hitVec)) {
                        return;
                    }
                }

                int oldSlot = mc.player.getInventory().selectedSlot;
                this.sendingSelf.set(true);

                try {
                    if (!this.maceOnly.getValue()) {
                        int maceSlot = this.findItemSlot(Items.MACE);
                        if (maceSlot == -1) {
                            return;
                        }

                        if (mc.player.getMainHandStack().getItem() != Items.MACE) {
                            if (this.inventorySwap.getValue()) {
                                InventoryUtil.inventorySwap(maceSlot, oldSlot);
                            } else {
                                mc.player.getInventory().selectedSlot = maceSlot;
                                mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(maceSlot));
                            }
                        }
                    }

                    mc.getNetworkHandler().sendPacket(PlayerInteractEntityC2SPacket.attack(this.targetPlayer, mc.player.isSneaking()));
                    mc.player.swingHand(Hand.MAIN_HAND);
                    if (!this.maceOnly.getValue()) {
                        int maceSlot = this.findItemSlot(Items.MACE);
                        if (maceSlot != -1) {
                            if (this.inventorySwap.getValue()) {
                                InventoryUtil.inventorySwap(maceSlot, oldSlot);
                            } else if (oldSlot != mc.player.getInventory().selectedSlot) {
                                mc.player.getInventory().selectedSlot = oldSlot;
                                mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(oldSlot));
                            }
                        }
                    }

                    if (this.rotate.getValue() && !this.shouldYawStep()) {
                        tcp.ROTATION.snapBack();
                    }
                } finally {
                    this.sendingSelf.set(false);
                }
            }
        }
    }

    private boolean checkGroundCondition() {
        if (!this.onlyGround.getValue()) {
            return true;
        }

        if (mc.player.isOnGround() || tcp.PLAYER.isInWeb(mc.player)) {
            BlockPos downPos = new BlockPosX(mc.player.getPos()).down();
            if (!mc.world.isAir(downPos)) {
                return true;
            }
        }

        return false;
    }

    private boolean shouldYawStep() {
        return this.whenElytra.getValue() || !mc.player.isFallFlying() && (!ElytraFly.INSTANCE.isOn() || !ElytraFly.INSTANCE.isFallFlying())
            ? this.yawStep.getValue() && !Velocity.INSTANCE.noRotation()
            : false;
    }

    private boolean faceVector(Vec3d directionVec) {
        if (!this.shouldYawStep()) {
            tcp.ROTATION.lookAt(directionVec);
            return true;
        } else {
            this.directionVec = directionVec;
            return tcp.ROTATION.inFov(directionVec, this.fov.getValueFloat()) || !this.checkFov.getValue();
        }
    }

    private Vec3d getAttackVec(PlayerEntity entity) {
        return MathUtil.getClosestPointToBox(mc.player.getEyePos(), entity.getBoundingBox());
    }

    private PlayerEntity findTargetPlayer() {
        PlayerEntity closest = null;
        double closestDist = this.attackRange.getValue();

        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player != mc.player && player.isAlive() && !player.isSpectator() && !tcp.FRIEND.isFriend(player)) {
                double dist = mc.player.distanceTo(player);
                if (dist < closestDist) {
                    closestDist = dist;
                    closest = player;
                }
            }
        }

        return closest;
    }

    private int findItemSlot(Item item) {
        return this.inventorySwap.getValue() ? InventoryUtil.findItemInventorySlot(item) : InventoryUtil.findItem(item);
    }
}
