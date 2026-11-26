// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\movement\ElytraFly.java
/*
 * 迁移自 AlienV4 (dev.luminous.mod.modules.impl.movement.ElytraFly) 增强版
 * 重命名：dev.luminous -> team.tcp，Alien -> tcp
 * 依赖确认：tcp.THREAD.getEntities/TIMER.get/ROTATION.getLastYaw/getLastPitch、
 *          Module.sendSequencedPacket、MovementUtil.directionSpeed/get-setMotion、MathUtil.clamp、
 *          IFireworkRocketEntity/ILivingEntity accessor、AntiCheat.INSTANCE.movementSync 均存在
 * 说明：新增速度模式（Static/Progressive）、Ramp/Step 递进、神龟递进、抗性自适应、
 *      悬停稳定、回弹/碰撞/切鞘翅重置；Alien 已移除旧版 InfiniteDura 选项，此处同步移除
 */
package team.tcp.mod.modules.impl.movement;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.MoveEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.TravelEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.events.impl.UpdateRotateEvent;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.player.MovementUtil;
import team.tcp.asm.accessors.IFireworkRocketEntity;
import team.tcp.asm.accessors.ILivingEntity;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.AntiCheat;
import team.tcp.mod.modules.settings.impl.BindSetting;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.item.ElytraItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * 鞘翅飞行：多模式（Control/Boost/Bounce/Freeze/Rotation/Pitch）。
 * Control 下支持 Static 直速与 Progressive 递进（Ramp/Step），并含神龟/抗性/悬停增强。
 */
public class ElytraFly extends Module {
    public static ElytraFly INSTANCE;
    public final EnumSetting<Mode> mode = this.add(new EnumSetting<>("Mode", Mode.Control));
    public final BooleanSetting packet = this.add(new BooleanSetting("Packet", false).setParent());
    private final SliderSetting packetDelay = this.add(new SliderSetting("PacketDelay", 0.0, 0.0, 10.0, 1.0, this.packet::isOpen));
    private final BooleanSetting setFlag = this.add(new BooleanSetting("SetFlag", false, () -> !this.mode.is(Mode.Bounce)));
    private final BooleanSetting firework = this.add(new BooleanSetting("Firework", false).setParent());
    public final BindSetting fireWork = this.add(new BindSetting("FireWorkBind", -1, this.firework::isOpen));
    public final BooleanSetting packetInteract = this.add(new BooleanSetting("PacketInteract", true, this.firework::isOpen));
    public final BooleanSetting inventory = this.add(new BooleanSetting("InventorySwap", true, this.firework::isOpen));
    public final BooleanSetting onlyOne = this.add(new BooleanSetting("OnlyOne", true, this.firework::isOpen));
    private final BooleanSetting usingPause = this.add(new BooleanSetting("UsingPause", true, this.firework::isOpen));
    private final BooleanSetting checkSpeed = this.add(
        new BooleanSetting("CheckSpeed", false, () -> this.firework.isOpen() && !this.mode.is(Mode.Bounce))
    );
    public final SliderSetting minSpeed = this.add(
        new SliderSetting("MinSpeed", 70.0, 0.0, 200.0, () -> this.firework.isOpen() && !this.mode.is(Mode.Bounce))
    );
    private final SliderSetting delay = this.add(new SliderSetting("Delay", 1000.0, 0.0, 20000.0, 50.0, this.firework::isOpen));
    public final BooleanSetting autoJump = this.add(new BooleanSetting("AutoJump", true, () -> this.mode.is(Mode.Bounce)));
    public final SliderSetting upPitch = this.add(new SliderSetting("UpPitch", 0.0, 0.0, 90.0, () -> this.mode.getValue() == Mode.Control));
    public final SliderSetting upFactor = this.add(new SliderSetting("UpFactor", 1.0, 0.0, 10.0, () -> this.mode.getValue() == Mode.Control));
    public final SliderSetting downFactor = this.add(new SliderSetting("FallSpeed", 1.0, 0.0, 10.0, () -> this.mode.getValue() == Mode.Control));

    public final EnumSetting<SpeedMode> speedMode = this.add(
        new EnumSetting<>("SpeedMode", SpeedMode.Static, () -> this.mode.getValue() == Mode.Control)
    );
    public final SliderSetting speed = this.add(
        new SliderSetting("Speed", 1.0, 0.0, 10.0, () -> this.mode.getValue() == Mode.Control && this.speedMode.is(SpeedMode.Static))
    );
    public final BooleanSetting speedLimit = this.add(new BooleanSetting("SpeedLimit", true, () -> this.mode.getValue() == Mode.Control));
    public final SliderSetting maxSpeed = this.add(
        new SliderSetting("MaxSpeed", 2.5, 0.1, 10.0, () -> this.speedLimit.getValue() && this.mode.getValue() == Mode.Control)
    );
    public final EnumSetting<ProgType> progType = this.add(
        new EnumSetting<>("ProgType", ProgType.Step, () -> this.mode.getValue() == Mode.Control && this.speedMode.is(SpeedMode.Progressive))
    );
    public final SliderSetting rampStartSpeed = this.add(
        new SliderSetting("RampStartSpeed", 0.7, 0.0, 10.0, 0.01, () -> this.mode.getValue() == Mode.Control && this.speedMode.is(SpeedMode.Progressive) && this.progType.is(ProgType.Ramp))
    );
    public final SliderSetting rampIncreasePerSecond = this.add(
        new SliderSetting("RampPerSecond", 0.5, 0.0, 10.0, 0.01, () -> this.mode.getValue() == Mode.Control && this.speedMode.is(SpeedMode.Progressive) && this.progType.is(ProgType.Ramp))
    );
    public final SliderSetting rampTargetSpeed = this.add(
        new SliderSetting("RampTargetSpeed", 2.5, 0.0, 10.0, 0.01, () -> this.mode.getValue() == Mode.Control && this.speedMode.is(SpeedMode.Progressive) && this.progType.is(ProgType.Ramp))
    );
    public final BooleanSetting onlyResistance = this.add(
        new BooleanSetting("OnlyResistance", false, () -> this.mode.getValue() == Mode.Control && this.speedMode.is(SpeedMode.Progressive) && this.progType.is(ProgType.Ramp))
    );
    public final SliderSetting progStartSpeed = this.add(
        new SliderSetting("ProgStartSpeed", 0.1, 0.0, 10.0, 0.01, () -> this.mode.getValue() == Mode.Control && this.speedMode.is(SpeedMode.Progressive) && this.progType.is(ProgType.Step))
    );
    public final SliderSetting progEndSpeed = this.add(
        new SliderSetting("ProgEndSpeed", 2.5, 0.0, 10.0, 0.01, () -> this.mode.getValue() == Mode.Control && this.speedMode.is(SpeedMode.Progressive) && this.progType.is(ProgType.Step))
    );
    public final SliderSetting progStep = this.add(
        new SliderSetting("ProgStep", 0.1, 0.001, 5.0, 0.01, () -> this.mode.getValue() == Mode.Control && this.speedMode.is(SpeedMode.Progressive) && this.progType.is(ProgType.Step))
    );
    public final SliderSetting progDelay = this.add(
        new SliderSetting("ProgDelay", 100.0, 10.0, 2000.0, 10.0, () -> this.mode.getValue() == Mode.Control && this.speedMode.is(SpeedMode.Progressive) && this.progType.is(ProgType.Step))
    );
    public final BooleanSetting resistanceAdapt = this.add(new BooleanSetting("ResistanceAdapt", false, () -> this.mode.getValue() == Mode.Control));
    public final SliderSetting resistanceStrength = this.add(
        new SliderSetting("ResistanceStrength", 0.7, 0.0, 1.0, 0.01, () -> this.mode.getValue() == Mode.Control && this.resistanceAdapt.getValue())
    );
    /** 神龟速度总开关 */
    public final BooleanSetting turtleSpeedToggle = this.add(new BooleanSetting("TurtleSpeed", false, () -> this.mode.getValue() == Mode.Control));
    /**
     * 神龟速度的工作模式（紧跟总开关，所以「神龟速度」这一组里第一节就是它）。
     *
     * <p>总开关开启后，只有真的「处于神龟状态」才由这里接管 —— 喝了缓慢药水或戴着海龟壳，
     * 判定见 {@link #inTurtleState()}；没有神龟状态时完全走普通飞行（{@code 速度模式} 的
     * {@code Speed} 或递进那一套）。原来那个「不神龟也压速度」的 {@code 神龟常态速度} 已删除。
     *
     * <ul>
     *   <li>{@link TurtleMode#Static} 固定：直接用下面的 {@code 神龟头盔速度}；</li>
     *   <li>{@link TurtleMode#Progressive} 递进：{@code 神龟初速} 按 {@code 神龟步长}/{@code 神龟延迟}
     *       一路加到 {@code 神龟终速}。</li>
     * </ul>
     */
    public final EnumSetting<TurtleMode> turtleMode = this.add(
        new EnumSetting<>("TurtleMode", TurtleMode.Static, () -> this.mode.getValue() == Mode.Control && this.turtleSpeedToggle.getValue())
            .setChinese("神龟模式")
    );
    public final SliderSetting turtleSpeed = this.add(
        new SliderSetting(
            "TurtleHelmetSpeed",
            0.7,
            0.0,
            10.0,
            () -> this.mode.getValue() == Mode.Control && this.turtleSpeedToggle.getValue() && this.turtleMode.is(TurtleMode.Static)
        )
    );
    public final SliderSetting turtleProgStartSpeed = this.add(
        new SliderSetting(
            "TurtleStart",
            0.1,
            0.0,
            10.0,
            0.01,
            () -> this.mode.getValue() == Mode.Control && this.turtleSpeedToggle.getValue() && this.turtleMode.is(TurtleMode.Progressive)
        )
    );
    public final SliderSetting turtleProgEndSpeed = this.add(
        new SliderSetting(
            "TurtleEnd",
            2.5,
            0.0,
            10.0,
            0.01,
            () -> this.mode.getValue() == Mode.Control && this.turtleSpeedToggle.getValue() && this.turtleMode.is(TurtleMode.Progressive)
        )
    );
    public final SliderSetting turtleProgStep = this.add(
        new SliderSetting(
            "TurtleStep",
            0.1,
            0.001,
            5.0,
            0.01,
            () -> this.mode.getValue() == Mode.Control && this.turtleSpeedToggle.getValue() && this.turtleMode.is(TurtleMode.Progressive)
        )
    );
    public final SliderSetting turtleProgDelay = this.add(
        new SliderSetting(
            "TurtleDelay",
            100.0,
            10.0,
            2000.0,
            10.0,
            () -> this.mode.getValue() == Mode.Control && this.turtleSpeedToggle.getValue() && this.turtleMode.is(TurtleMode.Progressive)
        )
    );
    public final BooleanSetting noDrag = this.add(new BooleanSetting("NoDrag", false, () -> this.mode.getValue() == Mode.Control));
    public final Timer fireworkTimer = new Timer();
    private final BooleanSetting autoStop = this.add(new BooleanSetting("AutoStop", true));
    private final BooleanSetting sprint = this.add(new BooleanSetting("Sprint", true, () -> this.mode.is(Mode.Bounce)));
    private final SliderSetting pitch = this.add(new SliderSetting("Pitch", 88.0, -90.0, 90.0, 0.1, () -> this.mode.is(Mode.Bounce)));
    private final BooleanSetting instantFly = this.add(new BooleanSetting("AutoStart", true, () -> !this.mode.is(Mode.Bounce)));
    private final SliderSetting timeout = this.add(new SliderSetting("Timeout", 0.0, 0.0, 1.0, 0.1, () -> !this.mode.is(Mode.Bounce)));
    private final SliderSetting sneakDownSpeed = this.add(new SliderSetting("DownSpeed", 1.0, 0.1, 10.0, () -> this.mode.getValue() == Mode.Control));
    private final SliderSetting boost = this.add(new SliderSetting("Boost", 1.0, 0.1, 4.0, () -> this.mode.getValue() == Mode.Boost));
    private final BooleanSetting freeze = this.add(new BooleanSetting("Freeze", false, () -> this.mode.is(Mode.Rotation)));
    private final BooleanSetting motionStop = this.add(new BooleanSetting("MotionStop", false, () -> this.mode.is(Mode.Rotation)));
    private final SliderSetting infiniteMaxSpeed = this.add(
        new SliderSetting("InfiniteMaxSpeed", 150.0, 50.0, 170.0, () -> this.mode.getValue() == Mode.Pitch)
    );
    private final SliderSetting infiniteMinSpeed = this.add(
        new SliderSetting("InfiniteMinSpeed", 25.0, 10.0, 70.0, () -> this.mode.getValue() == Mode.Pitch)
    );
    private final SliderSetting infiniteMaxHeight = this.add(
        new SliderSetting("InfiniteMaxHeight", 200, -50, 360, () -> this.mode.getValue() == Mode.Pitch)
    );
    public final BooleanSetting releaseSneak = this.add(new BooleanSetting("ReleaseSneak", false));
    private final Timer instantFlyTimer = new Timer();
    private final Timer speedRampTimer = new Timer();
    boolean prev;
    float prePitch;
    private boolean hasElytra = false;
    float yaw = 0.0F;
    float rotationPitch = 0.0F;
    boolean flying = false;
    int packetDelayInt = 0;
    private boolean down;
    private float lastInfinitePitch;
    private float infinitePitch;
    private double currentRampSpeed;
    private boolean rampInitialized;
    private boolean elytraSwitching = false;
    private final ProgressiveRamp normalProg = new ProgressiveRamp();
    private final ProgressiveRamp turtleProg = new ProgressiveRamp();

    public ElytraFly() {
        super("ElytraFly", Module.Category.Movement);
        this.setChinese("鞘翅飞行");
        INSTANCE = this;
        tcp.EVENT_BUS.subscribe(new FireWorkTweak());
    }

    private boolean canFirework() {
        if (!this.checkSpeed.getValue()) {
            return true;
        }

        Vec3d vel = mc.player.getVelocity();
        double speedMps = Math.sqrt(vel.x * vel.x + vel.y * vel.y + vel.z * vel.z);
        double speedKmph = speedMps * 72.0;
        return speedKmph < this.minSpeed.getValue();
    }

    public void off() {
        if (this.canFirework() && (!this.inventory.getValue() || EntityUtil.inInventory())) {
            if (this.onlyOne.getValue()) {
                for (Entity entity : tcp.THREAD.getEntities()) {
                    if (entity instanceof FireworkRocketEntity && ((IFireworkRocketEntity)entity).getShooter() == mc.player) {
                        return;
                    }
                }
            }

            INSTANCE.fireworkTimer.reset();
            if (mc.player.getMainHandStack().getItem() == Items.FIREWORK_ROCKET) {
                if (this.packetInteract.getValue()) {
                    sendSequencedPacket(id -> new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, id, tcp.ROTATION.getLastYaw(), tcp.ROTATION.getLastPitch()));
                } else {
                    mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
                }
            } else if (this.inventory.getValue() && InventoryUtil.findItemInventorySlot(Items.FIREWORK_ROCKET) != -1) {
                int firework = InventoryUtil.findItemInventorySlot(Items.FIREWORK_ROCKET);
                InventoryUtil.inventorySwap(firework, mc.player.getInventory().selectedSlot);
                if (this.packetInteract.getValue()) {
                    sendSequencedPacket(id -> new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, id, tcp.ROTATION.getLastYaw(), tcp.ROTATION.getLastPitch()));
                } else {
                    mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
                }

                InventoryUtil.inventorySwap(firework, mc.player.getInventory().selectedSlot);
                EntityUtil.syncInventory();
            } else {
                int firework = InventoryUtil.findItem(Items.FIREWORK_ROCKET);
                if (firework != -1) {
                    int old = mc.player.getInventory().selectedSlot;
                    InventoryUtil.switchToSlot(firework);
                    if (this.packetInteract.getValue()) {
                        sendSequencedPacket(
                            id -> new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, id, tcp.ROTATION.getLastYaw(), tcp.ROTATION.getLastPitch())
                        );
                    } else {
                        mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
                    }

                    InventoryUtil.switchToSlot(old);
                }
            }
        }
    }

    private void handlePacketMode() {
        if (!mc.player.isOnGround()) {
            this.packetDelayInt++;
            if (!((double)this.packetDelayInt <= this.packetDelay.getValue())) {
                int elytra = InventoryUtil.findItemInventorySlot(Items.ELYTRA);
                if (elytra != -1) {
                    mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, elytra, 0, SlotActionType.PICKUP, mc.player);
                    mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, 6, 0, SlotActionType.PICKUP, mc.player);
                    mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, elytra, 0, SlotActionType.PICKUP, mc.player);
                    if (!mc.player.isFallFlying()) {
                        mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
                        if (this.setFlag.getValue()) {
                            mc.player.startFallFlying();
                        }
                    }

                    if (this.firework.getValue()
                        && this.fireworkTimer.passed((long)this.delay.getValue())
                        && (MovementUtil.isMoving() || mc.options.jumpKey.isPressed())
                        && (!mc.player.isUsingItem() || !this.usingPause.getValue())
                        && mc.player.isFallFlying()) {
                        this.off();
                        this.fireworkTimer.reset();
                    }

                    mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, elytra, 0, SlotActionType.PICKUP, mc.player);
                    mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, 6, 0, SlotActionType.PICKUP, mc.player);
                    mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, elytra, 0, SlotActionType.PICKUP, mc.player);
                    this.packetDelayInt = 0;
                }
            }
        }
    }

    private boolean shouldHover() {
        return this.mode.getValue() == Mode.Freeze || this.mode.getValue() == Mode.Rotation;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (this.packet.getValue()) {
            this.handlePacketMode();
        }

        this.getInfinitePitch();
        this.flying = false;
        this.hasElytra = false;

        for (ItemStack is : mc.player.getArmorItems()) {
            if (is.getItem() instanceof ElytraItem) {
                this.hasElytra = true;
                break;
            }
        }

        this.handleElytraSwitch();

        if (this.mode.is(Mode.Bounce)) {
            ((ILivingEntity)mc.player).setLastJumpCooldown(0);
        } else {
            double x = mc.player.getX() - mc.player.prevX;
            double y = mc.player.getY() - mc.player.prevY;
            double z = mc.player.getZ() - mc.player.prevZ;
            double dist = Math.sqrt(x * x + z * z + y * y) / 1000.0;
            double div = 1.388888888888889E-5;
            float timer = tcp.TIMER.get();
            double speed = dist / div * timer;
            if (this.mode.getValue() == Mode.Boost) {
                this.boost();
            }

            if (!this.packet.getValue()
                && this.firework.getValue()
                && this.fireworkTimer.passed((long)this.delay.getValue())
                && (MovementUtil.isMoving() || this.mode.is(Mode.Rotation) && mc.options.jumpKey.isPressed())
                && (!mc.player.isUsingItem() || !this.usingPause.getValue())
                && this.isFallFlying()) {
                this.off();
                this.fireworkTimer.reset();
            }

            if (!this.isFallFlying() && this.hasElytra) {
                this.fireworkTimer.setMs(99999999L);
                if (!mc.player.isOnGround() && this.instantFly.getValue() && mc.player.getVelocity().getY() < 0.0) {
                    if (!this.instantFlyTimer.passed((long)(1000.0 * this.timeout.getValue()))) {
                        return;
                    }

                    this.instantFlyTimer.reset();
                    mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
                    if (this.setFlag.getValue()) {
                        mc.player.startFallFlying();
                    }
                }
            }
        }
    }

    @EventListener
    public void onMove(TravelEvent event) {
        if (this.packet.getValue() && this.shouldHover()) {
            boolean moving = mc.options.forwardKey.isPressed()
                || mc.options.backKey.isPressed()
                || mc.options.leftKey.isPressed()
                || mc.options.rightKey.isPressed()
                || mc.options.jumpKey.isPressed()
                || mc.options.sneakKey.isPressed();
            if (!moving) {
                mc.player.setVelocity(0.0, mc.player.getVelocity().y, 0.0);
                event.cancel();
                return;
            }
        }

        if (!nullCheck() && this.hasElytra && this.isFallFlying() && !event.isPost()) {
            if ((this.mode.is(Mode.Freeze) || this.mode.is(Mode.Rotation) && this.freeze.getValue())
                && !MovementUtil.isMoving()
                && !mc.options.jumpKey.isPressed()
                && !mc.options.sneakKey.isPressed()) {
                event.cancel();
            } else if (this.mode.getValue() == Mode.Control) {
                if (this.firework.getValue()) {
                    if (mc.options.sneakKey.isPressed() && mc.player.input.jumping) {
                        this.setY(0.0);
                    } else if (mc.options.sneakKey.isPressed()) {
                        this.setY(-this.sneakDownSpeed.getValue());
                    } else if (mc.player.input.jumping) {
                        this.setY(this.upFactor.getValue());
                    } else {
                        this.setY(-3.0E-11 * this.downFactor.getValue());
                    }

                    double[] dir = MovementUtil.directionSpeed(this.getEffectiveSpeed());
                    this.setX(dir[0]);
                    this.setZ(dir[1]);
                } else {
                    Vec3d lookVec = this.getRotationVec(mc.getRenderTickCounter().getTickDelta(true));
                    double lookDist = Math.sqrt(lookVec.x * lookVec.x + lookVec.z * lookVec.z);
                    double motionDist = Math.sqrt(this.getX() * this.getX() + this.getZ() * this.getZ());
                    if (mc.player.input.sneaking) {
                        this.setY(-this.sneakDownSpeed.getValue());
                    } else if (!mc.player.input.jumping) {
                        this.setY(-3.0E-11 * this.downFactor.getValue());
                    }

                    if (mc.player.input.jumping) {
                        if (motionDist > this.upFactor.getValue() / this.upFactor.getMax()) {
                            double rawUpSpeed = motionDist * 0.01325;
                            this.setY(this.getY() + rawUpSpeed * 3.2);
                            this.setX(this.getX() - lookVec.x * rawUpSpeed / lookDist);
                            this.setZ(this.getZ() - lookVec.z * rawUpSpeed / lookDist);
                        } else {
                            double[] dir = MovementUtil.directionSpeed(this.getEffectiveSpeed());
                            this.setX(dir[0]);
                            this.setZ(dir[1]);
                        }
                    }

                    if (lookDist > 0.0) {
                        this.setX(this.getX() + (lookVec.x / lookDist * motionDist - this.getX()) * 0.1);
                        this.setZ(this.getZ() + (lookVec.z / lookDist * motionDist - this.getZ()) * 0.1);
                    }

                    if (!mc.player.input.jumping) {
                        double[] dir = MovementUtil.directionSpeed(this.getEffectiveSpeed());
                        this.setX(dir[0]);
                        this.setZ(dir[1]);
                    }

                    if (!this.noDrag.getValue()) {
                        if (this.resistanceAdapt.getValue()) {
                            this.applyResistanceAdapt();
                        } else {
                            this.setY(this.getY() * 0.99F);
                            this.setX(this.getX() * 0.98F);
                            this.setZ(this.getZ() * 0.99F);
                        }
                    }

                    double finalDist = Math.sqrt(this.getX() * this.getX() + this.getZ() * this.getZ());
                    if (this.speedLimit.getValue() && finalDist > this.maxSpeed.getValue()) {
                        this.setX(this.getX() * this.maxSpeed.getValue() / finalDist);
                        this.setZ(this.getZ() * this.maxSpeed.getValue() / finalDist);
                    }

                    event.cancel();
                    mc.player.move(MovementType.SELF, mc.player.getVelocity());
                }
            }
        }
    }

    public static boolean recastElytra(ClientPlayerEntity player) {
        if (checkConditions(player) && ignoreGround(player)) {
            player.networkHandler.sendPacket(new ClientCommandC2SPacket(player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
            if (INSTANCE.setFlag.getValue()) {
                mc.player.startFallFlying();
            }

            return true;
        } else {
            return false;
        }
    }

    public static boolean checkConditions(ClientPlayerEntity player) {
        ItemStack itemStack = player.getEquippedStack(EquipmentSlot.CHEST);
        return !player.getAbilities().flying && !player.hasVehicle() && !player.isClimbing() && itemStack.isOf(Items.ELYTRA) && ElytraItem.isUsable(itemStack);
    }

    private static boolean ignoreGround(ClientPlayerEntity player) {
        if (!player.isTouchingWater() && !player.hasStatusEffect(StatusEffects.LEVITATION)) {
            ItemStack itemStack = player.getEquippedStack(EquipmentSlot.CHEST);
            if (itemStack.isOf(Items.ELYTRA) && ElytraItem.isUsable(itemStack)) {
                player.startFallFlying();
                return true;
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    @Override
    public String getInfo() {
        return this.mode.getValue().name();
    }

    @Override
    public void onEnable() {
        if (!nullCheck()) {
            this.hasElytra = false;
            this.yaw = mc.player.getYaw();
            this.rotationPitch = mc.player.getPitch();
        }

        this.resetSpeedRamp();
        this.resetAllProgressives();
    }

    @Override
    public void onDisable() {
        this.resetSpeedRamp();
        this.resetAllProgressives();
        if (!nullCheck() && this.releaseSneak.getValue()) {
            mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.RELEASE_SHIFT_KEY));
        }
    }

    private void boost() {
        if (this.hasElytra && this.isFallFlying()) {
            float yaw = (float)Math.toRadians(mc.player.getYaw());
            if (mc.options.forwardKey.isPressed()) {
                mc.player.addVelocity(-MathHelper.sin(yaw) * this.boost.getValueFloat() / 10.0F, 0.0, MathHelper.cos(yaw) * this.boost.getValueFloat() / 10.0F);
            }
        }
    }

    @EventListener(priority = -9999)
    public void onRotation(UpdateRotateEvent event) {
        if (!nullCheck()) {
            if (this.mode.is(Mode.Rotation) && this.isFallFlying()) {
                if (MovementUtil.isMoving()) {
                    if (mc.options.jumpKey.isPressed()) {
                        this.rotationPitch = -45.0F;
                    } else if (mc.options.sneakKey.isPressed()) {
                        this.rotationPitch = 45.0F;
                    } else {
                        this.rotationPitch = -1.9F;
                        if (this.motionStop.getValue()) {
                            this.setY(0.0);
                        }
                    }
                } else if (mc.options.jumpKey.isPressed()) {
                    this.rotationPitch = -89.0F;
                } else if (mc.options.sneakKey.isPressed()) {
                    this.rotationPitch = 89.0F;
                } else if (this.motionStop.getValue()) {
                    this.setY(0.0);
                }

                if (mc.options.forwardKey.isPressed() || mc.options.backKey.isPressed() || mc.options.leftKey.isPressed() || mc.options.rightKey.isPressed()) {
                    this.yaw = Sprint.getSprintYaw(mc.player.getYaw());
                } else if (this.motionStop.getValue()) {
                    this.setX(0.0);
                    this.setZ(0.0);
                }

                event.setYaw(this.yaw);
                event.setPitch(this.rotationPitch);
            } else if (this.mode.is(Mode.Pitch) && this.isFallFlying()) {
                event.setPitch(this.infinitePitch);
            } else if (this.mode.is(Mode.Bounce) && this.isFallFlying()) {
                event.setPitch(this.pitch.getValueFloat());
            }
        }
    }

    protected final Vec3d getRotationVector(float pitch, float yaw) {
        float f = pitch * (float) (Math.PI / 180.0);
        float g = -yaw * (float) (Math.PI / 180.0);
        float h = MathHelper.cos(g);
        float i = MathHelper.sin(g);
        float j = MathHelper.cos(f);
        float k = MathHelper.sin(f);
        return new Vec3d(i * j, -k, h * j);
    }

    public Vec3d getRotationVec(float tickDelta) {
        return this.getRotationVector(-this.upPitch.getValueFloat(), mc.player.getYaw(tickDelta));
    }

    @EventListener
    private void onPlayerMove(MoveEvent event) {
        if (this.autoStop.getValue() && this.isFallFlying()) {
            int chunkX = (int)(mc.player.getX() / 16.0);
            int chunkZ = (int)(mc.player.getZ() / 16.0);
            if (!mc.world.getChunkManager().isChunkLoaded(chunkX, chunkZ)) {
                event.cancel();
            }
        }
    }

    @EventListener
    private void onTick(ClientTickEvent event) {
        if (!nullCheck() && this.mode.is(Mode.Bounce) && this.hasElytra) {
            if (this.autoJump.getValue()) {
                mc.options.jumpKey.setPressed(true);
            }

            if (event.isPost()) {
                if (!this.isFallFlying()) {
                    mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
                }

                if (checkConditions(mc.player) && !this.sprint.getValue()) {
                    if (this.isFallFlying()) {
                        mc.player.setSprinting(mc.player.isOnGround());
                    } else {
                        mc.player.setSprinting(true);
                    }
                }
            } else if (checkConditions(mc.player) && this.sprint.getValue()) {
                mc.player.setSprinting(true);
            }
        }
    }

    @EventListener
    private void onPacketSend(PacketEvent.Send event) {
        if (!nullCheck()
            && this.mode.is(Mode.Bounce)
            && this.hasElytra
            && event.getPacket() instanceof ClientCommandC2SPacket
            && ((ClientCommandC2SPacket)event.getPacket()).getMode().equals(ClientCommandC2SPacket.Mode.START_FALL_FLYING)
            && !this.sprint.getValue()) {
            mc.player.setSprinting(true);
        }
    }

    @EventListener
    private void onPacketReceive(PacketEvent.Receive event) {
        if (!nullCheck()) {
            if (this.mode.getValue() == Mode.Control && event.getPacket() instanceof PlayerPositionLookS2CPacket) {
                this.resetSpeedRamp();
                this.resetAllProgressives();
            }

            if (this.mode.is(Mode.Bounce) && this.hasElytra && event.getPacket() instanceof PlayerPositionLookS2CPacket) {
                mc.player.stopFallFlying();
            }
        }
    }

    @EventListener
    public void travel(TravelEvent event) {
        if (!nullCheck() && !AntiCheat.INSTANCE.movementSync()) {
            if (this.mode.is(Mode.Bounce) && this.hasElytra) {
                if (event.isPre()) {
                    this.prev = true;
                    this.prePitch = mc.player.getPitch();
                    mc.player.setPitch(this.pitch.getValueFloat());
                } else if (this.prev) {
                    this.prev = false;
                    mc.player.setPitch(this.prePitch);
                }
            } else if (this.mode.is(Mode.Pitch) && this.isFallFlying()) {
                if (event.isPre()) {
                    this.prev = true;
                    this.prePitch = mc.player.getPitch();
                    mc.player.setPitch(this.lastInfinitePitch);
                } else if (this.prev) {
                    this.prev = false;
                    mc.player.setPitch(this.prePitch);
                }
            }

            if (this.mode.getValue() == Mode.Control
                && this.isFallFlying()
                && (mc.player.horizontalCollision || mc.player.verticalCollision || mc.player.isInsideWall())) {
                this.resetSpeedRamp();
                this.resetAllProgressives();
            }
        }
    }

    /**
     * 是否处于「神龟」状态：喝了神龟药水（缓慢）或戴着海龟壳。
     *
     * <p>原实现只认 {@code StatusEffects.SLOWNESS}，没喝药时「神龟头盔速度」永远用不上 ——
     * 面板上留着一个永远不生效的滑条，业主就把它当成「死功能」。这里把海龟壳也算进来。
     */
    private boolean inTurtleState() {
        return mc.player.hasStatusEffect(StatusEffects.SLOWNESS)
            || mc.player.getEquippedStack(EquipmentSlot.HEAD).isOf(Items.TURTLE_HELMET);
    }

    private double getEffectiveSpeed() {
        if (this.mode.getValue() != Mode.Control) {
            return this.speed.getValue();
        }
        // 神龟速度只在「真正的神龟状态」下接管；没有神龟状态就一路落到下面的普通飞行速度
        if (this.turtleSpeedToggle.getValue() && this.inTurtleState()) {
            if (this.turtleMode.is(TurtleMode.Progressive)) {
                return this.getProgressiveSpeed(this.turtleProg, this.turtleProgStartSpeed, this.turtleProgStep, this.turtleProgDelay, this.turtleProgEndSpeed);
            }
            return this.turtleSpeed.getValue();
        }
        if (this.speedMode.is(SpeedMode.Static)) {
            return this.speed.getValue();
        }
        if (this.progType.is(ProgType.Ramp)) {
            return this.onlyResistance.getValue() && !mc.player.hasStatusEffect(StatusEffects.SLOWNESS)
                ? this.speed.getValue()
                : this.getRampedSpeed();
        }
        return this.getProgressiveSpeed(this.normalProg, this.progStartSpeed, this.progStep, this.progDelay, this.progEndSpeed);
    }

    private double getRampedSpeed() {
        if (!MovementUtil.isMoving()) {
            this.currentRampSpeed = this.rampStartSpeed.getValue();
            this.speedRampTimer.reset();
            this.rampInitialized = true;
            return this.currentRampSpeed;
        }

        if (!this.rampInitialized) {
            this.currentRampSpeed = this.rampStartSpeed.getValue();
            this.speedRampTimer.reset();
            this.rampInitialized = true;
            return this.currentRampSpeed;
        }

        double elapsedSeconds = this.speedRampTimer.getMs() / 1000.0;
        if (elapsedSeconds > 0.0) {
            this.currentRampSpeed = Math.min(this.rampTargetSpeed.getValue(), this.currentRampSpeed + elapsedSeconds * this.rampIncreasePerSecond.getValue());
            this.speedRampTimer.reset();
        }

        return this.currentRampSpeed;
    }

    private void resetSpeedRamp() {
        this.currentRampSpeed = this.rampStartSpeed.getValue();
        this.rampInitialized = false;
        this.speedRampTimer.reset();
    }

    private double getProgressiveSpeed(ProgressiveRamp ramp, SliderSetting start, SliderSetting step, SliderSetting delayMs, SliderSetting end) {
        if (this.elytraSwitching || !MovementUtil.isMoving()) {
            this.resetProgressiveRamp(ramp);
            return start.getValue();
        }

        if (!ramp.initialized) {
            ramp.initialized = true;
            ramp.current = start.getValue();
            ramp.timer.reset();
            return ramp.current;
        }

        long delayMsValue = (long)Math.max(10.0, delayMs.getValue());
        long elapsed = ramp.timer.getMs();
        if (elapsed >= delayMsValue) {
            long increments = elapsed / delayMsValue;
            ramp.current = Math.min(end.getValue(), ramp.current + step.getValue() * increments);
            ramp.timer.reset();
            ramp.timer.setMs(elapsed % delayMsValue);
        }

        return ramp.current;
    }

    private void resetProgressiveRamp(ProgressiveRamp ramp) {
        ramp.initialized = false;
        ramp.current = 0.0;
        ramp.timer.reset();
    }

    private void resetAllProgressives() {
        this.resetProgressiveRamp(this.normalProg);
        this.resetProgressiveRamp(this.turtleProg);
    }

    private void handleElytraSwitch() {
        if (this.mode.getValue() != Mode.Control) {
            this.elytraSwitching = false;
            return;
        }

        ItemStack chest = mc.player.getEquippedStack(EquipmentSlot.CHEST);
        if (chest.isOf(Items.ELYTRA) && chest.getItem() instanceof ElytraItem) {
            int maxDurability = chest.getMaxDamage();
            int remaining = maxDurability - chest.getDamage();
            double percent = maxDurability > 0 ? remaining * 100.0 / maxDurability : 100.0;
            if (percent <= 2.0) {
                this.elytraSwitching = true;
            } else if (this.elytraSwitching) {
                this.elytraSwitching = false;
                this.resetAllProgressives();
            }
        } else {
            this.elytraSwitching = false;
        }
    }

    private static final class ProgressiveRamp {
        private double current;
        private boolean initialized;
        private final Timer timer = new Timer();
    }

    private void applyResistanceAdapt() {
        double motionX = this.getX();
        double motionY = this.getY();
        double motionZ = this.getZ();
        double horizontalSpeed = Math.sqrt(motionX * motionX + motionZ * motionZ);
        double descendBoost = MathHelper.clamp(-motionY * 2.0, 0.0, 1.0);
        double ascendPenalty = MathHelper.clamp(motionY * 2.0, 0.0, 1.0);
        double pitchWeight = Math.abs(mc.player.getPitch()) / 90.0;
        double speedWeight = this.speedLimit.getValue()
            ? MathHelper.clamp(horizontalSpeed / Math.max(0.1, this.maxSpeed.getValue()), 0.0, 1.0)
            : MathHelper.clamp(horizontalSpeed / Math.max(0.1, this.speed.getValue()), 0.0, 1.0);
        double targetHorizontalDrag = MathHelper.clamp(0.91 + descendBoost * 0.04 + speedWeight * 0.02 - ascendPenalty * 0.03 + pitchWeight * 0.01, 0.88, 0.995);
        double targetVerticalDrag = MathHelper.clamp(0.9 + descendBoost * 0.06 + pitchWeight * 0.03 - ascendPenalty * 0.05, 0.85, 0.995);
        double strength = this.resistanceStrength.getValue();
        double horizontalDrag = this.lerp(0.985, targetHorizontalDrag, strength);
        double verticalDrag = this.lerp(0.99, targetVerticalDrag, strength);
        this.setX(motionX * horizontalDrag);
        this.setY(motionY * verticalDrag);
        this.setZ(motionZ * horizontalDrag);
    }

    private double lerp(double start, double end, double delta) {
        return start + (end - start) * delta;
    }

    private double getX() {
        return MovementUtil.getMotionX();
    }

    private void setX(double f) {
        MovementUtil.setMotionX(f);
    }

    private double getY() {
        return MovementUtil.getMotionY();
    }

    private void setY(double f) {
        MovementUtil.setMotionY(f);
    }

    private double getZ() {
        return MovementUtil.getMotionZ();
    }

    private void setZ(double f) {
        MovementUtil.setMotionZ(f);
    }

    private void getInfinitePitch() {
        this.lastInfinitePitch = this.infinitePitch;
        double currentPlayerSpeed = Math.hypot(mc.player.getX() - mc.player.prevX, mc.player.getZ() - mc.player.prevZ);
        if (mc.player.getY() < this.infiniteMaxHeight.getValue()) {
            if (currentPlayerSpeed * 72.0 < this.infiniteMinSpeed.getValue() && !this.down) {
                this.down = true;
            }

            if (currentPlayerSpeed * 72.0 > this.infiniteMaxSpeed.getValue() && this.down) {
                this.down = false;
            }
        } else {
            this.down = true;
        }

        this.infinitePitch = this.down ? (this.infinitePitch += 3.0F) : (this.infinitePitch -= 3.0F);
        this.infinitePitch = MathUtil.clamp(this.infinitePitch, -40.0F, 40.0F);
    }

    public boolean isFallFlying() {
        return mc.player.isFallFlying() || this.packet.getValue() && this.hasElytra && !mc.player.isOnGround() || this.flying;
    }

    public class FireWorkTweak {
        boolean press;

        @EventListener
        public void onTick(ClientTickEvent event) {
            if (!Module.nullCheck() && !event.isPost() && (!ElytraFly.this.inventory.getValue() || EntityUtil.inInventory())) {
                if (Wrapper.mc.currentScreen == null) {
                    if (ElytraFly.this.fireWork.isPressed()) {
                        if (!this.press
                            && ElytraFly.this.fireworkTimer.passed((long)ElytraFly.this.delay.getValue())
                            && (!Wrapper.mc.player.isUsingItem() || !ElytraFly.this.usingPause.getValue())
                            && ElytraFly.this.isFallFlying()) {
                            ElytraFly.this.off();
                            ElytraFly.this.fireworkTimer.reset();
                        }

                        this.press = true;
                    } else {
                        this.press = false;
                    }
                } else {
                    this.press = false;
                }
            }
        }
    }

    public enum SpeedMode {
        Static,
        Progressive
    }

    public enum ProgType {
        Ramp,
        Step
    }

    /** 神龟速度的工作模式：固定（两个固定速度）/ 递进（初速→终速） */
    public enum TurtleMode {
        Static,
        Progressive
    }

    public enum Mode {
        Control,
        Boost,
        Bounce,
        Freeze,
        None,
        Rotation,
        Pitch
    }
}
