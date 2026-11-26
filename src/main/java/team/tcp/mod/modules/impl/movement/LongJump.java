// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/movement/LongJump.java
// 参考实现（只取算法，未照搬类结构）：
//   AlienV4-Modify-0.9.8 / movement/LongJump.java   —— Strafe 四段速度机 + 风弹投掷阶段机
//   OpenMio-main      / movement/LongJumpModule.java—— Strafe 主体（与本实现同构）
//   bullww            / movement/LongJump.java      —— Strafe 收敛写法
//   bullww            / movement/LongJumpPlus.java  —— 风弹下抛 + 前向补速
// 相对参考实现新增的部分（都是为了在严格反作弊下活得久一点）：
//   1. LagCheck：收到服务端拉回（ServerChangePositionEvent）立即清空速度机/阶段机。
//      在已被拉回的状态下继续叠速度，是连跳类模块被直接 ban 的最主要原因。
//   2. MaxSpeed：水平速度硬上限。参考实现只有 min(speed, 10.0)，对 NCP 的 survivalfly 等于没上限。
//      默认 0.45；NCP 服务建议压到 0.36（NCP 空中水平容忍约 0.36/tick）。
//   3. MaxTicks：单次滞空最多加速多少 tick，超了就收手等落地，把「连续异常位移」压到最短。
//   4. BoostY：起跳竖直速度可调（参考实现写死 0.3999 + 跳跃提升）。0.42 以上会同时触发 survivalfly 竖直校验。
//   5. 风弹模式默认不额外补速（UpY=0）：风弹下抛的抬升是服务端 Explosion 自己算的，
//      客户端再 addVelocity 等于凭空多位移，Grim 的 Explosion 期望值对账必中招。
//   6. 与其它抢占 MoveEvent 的模块互斥，避免同 tick 双写导致位移跳变。
package team.tcp.mod.modules.impl.movement;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.MoveEvent;
import team.tcp.api.events.impl.MovedEvent;
import team.tcp.api.events.impl.ServerChangePositionEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.player.MovementUtil;
import team.tcp.api.utils.world.BlockPosX;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.movement.Fly;
import team.tcp.mod.modules.impl.movement.HoleSnap;
import team.tcp.mod.modules.impl.movement.PacketFly;
import team.tcp.mod.modules.impl.movement.Speed;
import team.tcp.mod.modules.settings.enums.SwingSide;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.util.Hand;

/**
 * 长跳：Strafe 模式走经典四段速度机；WindCharge 模式走风弹下抛 + 前向推进。
 * <p>反作弊取向：Strafe 在 NCP/老反作弊上可用；Grim 会在 1-3 tick 内判 Prediction，此时请用 WindCharge 模式
 * 并把 UpY 保持 0（等同原版风弹跳，服务端物理一致）。</p>
 */
public class LongJump extends Module {
    public static LongJump INSTANCE;

    public enum Mode {
        Strafe,
        WindCharge
    }

    // ---- Strafe ----
    private final EnumSetting<Mode> mode = this.add(new EnumSetting<Mode>("Mode", Mode.Strafe));
    private final SliderSetting strafeSpeed = this.add(new SliderSetting("Speed", 0.2873, 0.0, 1.0, 1.0E-4, () -> this.mode.is(Mode.Strafe)));
    private final BooleanSetting jump = this.add(new BooleanSetting("Jump", true, () -> this.mode.is(Mode.Strafe)));
    private final SliderSetting lagTime = this.add(new SliderSetting("LagTime", 500.0, 0.0, 1000.0, 1.0, () -> this.mode.is(Mode.Strafe)));
    private final SliderSetting boostY = this.add(new SliderSetting("BoostY", 0.3999, 0.0, 0.6, 1.0E-4, () -> this.mode.is(Mode.Strafe)));
    private final BooleanSetting airStop = this.add(new BooleanSetting("AirStop", false));

    // ---- 反作弊 ----
    private final BooleanSetting lagCheck = this.add(new BooleanSetting("LagCheck", true));
    private final SliderSetting maxSpeed = this.add(new SliderSetting("MaxSpeed", 0.45, 0.15, 3.0, 0.01));
    private final SliderSetting maxTicks = this.add(new SliderSetting("MaxTicks", 20, 0, 60));

    // ---- 风弹 ----
    private final SliderSetting boostSpeed = this.add(new SliderSetting("BoostSpeed", 0.8, 0.0, 5.0, 0.05, () -> this.mode.is(Mode.WindCharge)));
    private final SliderSetting boostTicks = this.add(new SliderSetting("BoostTicks", 6, 0, 40, () -> this.mode.is(Mode.WindCharge)));
    private final SliderSetting upY = this.add(new SliderSetting("UpY", 0.0, 0.0, 1.0, 0.01, () -> this.mode.is(Mode.WindCharge)));
    private final BooleanSetting onlyGround = this.add(new BooleanSetting("OnlyGround", true, () -> this.mode.is(Mode.WindCharge)));
    private final SliderSetting windDelay = this.add(new SliderSetting("WindDelay", 300.0, 0.0, 1000.0, 10.0, () -> this.mode.is(Mode.WindCharge)));
    private final SliderSetting activeTime = this.add(new SliderSetting("ActiveTime", 250.0, 0.0, 2000.0, 10.0, () -> this.mode.is(Mode.WindCharge)));
    private final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", false, () -> this.mode.is(Mode.WindCharge)));
    private final BooleanSetting inventorySwap = this.add(new BooleanSetting("InventorySwap", false, () -> this.mode.is(Mode.WindCharge)));

    private final Timer lagTimer = new Timer();
    private final Timer flowTimer = new Timer();
    private final Timer chargeTimer = new Timer();
    private double speed;
    private double distance;
    private int stage = 4;
    private boolean boost;
    private boolean stop;
    private int strafeTicks;
    private int boostTicksUsed;
    // 风弹阶段：0 空闲 / 1 等风弹生效 / 2 推进中
    private int phase;

    public LongJump() {
        super("LongJump", "Strafe / wind charge long jump", Module.Category.Movement);
        this.setChinese("长跳");
        INSTANCE = this;
    }

    @Override
    public String getInfo() {
        return this.mode.getValue().name();
    }

    @Override
    public void onEnable() {
        if (!LongJump.nullCheck()) {
            this.speed = MovementUtil.getSpeed(false);
            this.distance = MovementUtil.getDistance2D();
        }
        this.stage = 4;
        this.boost = false;
        this.stop = false;
        this.strafeTicks = 0;
        this.phase = 0;
        this.lagTimer.reset();
        this.chargeTimer.reset();
    }

    @Override
    public void onDisable() {
        this.resetStrafe();
        this.phase = 0;
    }

    /** 服务端拉回：速度机与阶段机一起复位，避免「被拉回还继续叠」这种最容易被封的形态 */
    @EventListener
    public void onServerPosition(ServerChangePositionEvent event) {
        if (!this.lagCheck.getValue()) {
            return;
        }
        this.resetStrafe();
        this.lagTimer.reset();
        this.stop = false;
        this.phase = 0;
        this.chargeTimer.reset();
    }

    @EventListener
    public void onMoved(MovedEvent event) {
        if (LongJump.nullCheck()) {
            return;
        }
        double dx = mc.player.getX() - mc.player.prevX;
        double dz = mc.player.getZ() - mc.player.prevZ;
        this.distance = Math.sqrt(dx * dx + dz * dz);
    }

    @EventListener
    public void onMove(MoveEvent event) {
        if (LongJump.nullCheck()) {
            return;
        }
        if (this.mode.is(Mode.WindCharge)) {
            this.onWindChargeMove(event);
            return;
        }
        this.onStrafeMove(event);
    }

    // ------------------------------------------------------------------ Strafe

    private void onStrafeMove(MoveEvent event) {
        if (!MovementUtil.isMoving()) {
            if (this.airStop.getValue()) {
                MovementUtil.setMotionX(0.0);
                MovementUtil.setMotionZ(0.0);
            }
            this.resetStrafe();
            this.stop = true;
            return;
        }
        if (this.paused()) {
            this.resetStrafe();
            return;
        }
        if (this.stop) {
            this.stop = false;
            return;
        }
        if (!this.lagTimer.passed((long) this.lagTime.getValue())) {
            return;
        }
        // 单次滞空的加速 tick 上限：连续异常位移越长，服务端判定越容易命中
        if (this.maxTicks.getValueInt() > 0) {
            if (mc.player.isOnGround()) {
                this.strafeTicks = 0;
            } else if (++this.strafeTicks > this.maxTicks.getValueInt()) {
                this.resetStrafe();
                return;
            }
        }

        double base = MovementUtil.getSpeed(false, this.strafeSpeed.getValue());
        if (this.stage == 1) {
            this.speed = 1.35 * base - 0.01;
        } else if (this.stage == 2 && mc.player.isOnGround() && (mc.options.jumpKey.isPressed() || this.jump.getValue())) {
            double yMotion = this.boostY.getValue() + MovementUtil.getJumpSpeed();
            MovementUtil.setMotionY(yMotion);
            event.setY(yMotion);
            this.speed *= this.boost ? 1.6835 : 1.395;
        } else if (this.stage == 3) {
            this.speed = this.distance - 0.66 * (this.distance - base);
            this.boost = !this.boost;
        } else {
            boolean collide = BlockUtil.canCollide(mc.player, mc.player.getBoundingBox().offset(0.0, MovementUtil.getMotionY(), 0.0));
            if ((collide || mc.player.verticalCollision) && this.stage > 0) {
                this.stage = 1;
            }
            this.speed = this.distance - this.distance / 159.0;
        }

        this.speed = Math.max(this.speed, base);
        // 上限兜底：硬上限不低于基础速度，否则会把自己压成比原版还慢
        this.speed = Math.min(this.speed, Math.max(this.maxSpeed.getValue(), base));
        this.speed = Math.min(this.speed, 10.0);

        float forward = mc.player.input.movementForward;
        float strafe = mc.player.input.movementSideways;
        float yaw = mc.player.getYaw();
        if (forward != 0.0f) {
            if (strafe > 0.0f) {
                yaw += forward > 0.0f ? -45.0f : 45.0f;
            } else if (strafe < 0.0f) {
                yaw += forward > 0.0f ? 45.0f : -45.0f;
            }
            strafe = 0.0f;
            forward = forward > 0.0f ? 1.0f : (forward < 0.0f ? -1.0f : 0.0f);
        }
        double sin = Math.sin(Math.toRadians(yaw + 90.0f));
        double cos = Math.cos(Math.toRadians(yaw + 90.0f));
        event.setX((forward * this.speed * cos + strafe * this.speed * sin) * 0.99);
        event.setZ((forward * this.speed * sin - strafe * this.speed * cos) * 0.99);
        this.stage++;
    }

    private void resetStrafe() {
        this.stage = 4;
        this.speed = 0.0;
        this.distance = 0.0;
        this.boost = false;
        this.strafeTicks = 0;
    }

    /** 会被服务端物理直接推翻的状态一律不加速：骑乘/梯子/创造飞行/鞘翅/液体/蜘蛛网/其它移动模块 */
    private boolean paused() {
        if (mc.player.isRiding() || mc.player.isHoldingOntoLadder() || mc.player.getAbilities().flying || mc.player.isFallFlying()) {
            return true;
        }
        if (mc.player.isTouchingWater() || mc.player.isInLava() || tcp.PLAYER.isInWeb(mc.player)) {
            return true;
        }
        return Fly.INSTANCE.isOn() || PacketFly.INSTANCE.isOn() || Speed.INSTANCE.isOn() || HoleSnap.INSTANCE.isOn();
    }

    // -------------------------------------------------------------- WindCharge

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (LongJump.nullCheck() || event.isPost() || !this.mode.is(Mode.WindCharge)) {
            return;
        }
        if (this.paused()) {
            this.phase = 0;
            return;
        }
        if (this.phase == 2) {
            if (this.flowTimer.passedMs(this.activeTime.getValue())) {
                this.phase = 0;
                this.chargeTimer.reset();
            }
            return;
        }
        if (this.phase == 1) {
            // 等风弹真正在服务端爆炸再给推进，提前给等于凭空加速
            if (this.flowTimer.passedMs(this.windDelay.getValue())) {
                if (this.upY.getValue() > 0.0) {
                    mc.player.addVelocity(0.0, this.upY.getValue(), 0.0);
                }
                this.phase = 2;
                this.boostTicksUsed = 0;
                this.flowTimer.reset();
            }
            return;
        }
        if (this.onlyGround.getValue() && !this.groundOk()) {
            return;
        }
        if (!this.chargeTimer.passedMs(Math.max(100.0, this.windDelay.getValue()))) {
            return;
        }
        if (this.hasWindCharge() && this.throwWindCharge()) {
            this.phase = 1;
            this.flowTimer.reset();
            this.chargeTimer.reset();
        }
    }

    private void onWindChargeMove(MoveEvent event) {
        if (this.phase != 2) {
            return;
        }
        // 只推进限定 tick：持续每 tick 钉住速度，NCP 的 survivalfly 一眼就看出来
        if (this.boostTicksUsed >= this.boostTicks.getValueInt()) {
            return;
        }
        this.boostTicksUsed++;
        double target = this.boostSpeed.getValue();
        double current = Math.sqrt(event.getX() * event.getX() + event.getZ() * event.getZ());
        // 只前推、不减速：当前已经在更快就别压回去
        double speed = Math.max(current, target);
        double yaw = Math.toRadians(mc.player.getYaw());
        event.setX(-Math.sin(yaw) * speed);
        event.setZ(Math.cos(yaw) * speed);
    }

    private boolean groundOk() {
        if (!mc.player.isOnGround() && !tcp.PLAYER.isInWeb(mc.player)) {
            return false;
        }
        return !mc.world.isAir(new BlockPosX(mc.player.getPos()).down());
    }

    private boolean hasWindCharge() {
        return InventoryUtil.findItem(Items.WIND_CHARGE) != -1 || InventoryUtil.findItemInventorySlot(Items.WIND_CHARGE) != -1;
    }

    /**
     * 下抛风弹（pitch 90）。顺序与自动药水一致：先 snapAt 让移动包与交互包朝向一致，
     * 再发交互包，最后 snapBack——Grim 的 rotation 一致性检查就是这么过的。
     */
    private boolean throwWindCharge() {
        int slot = this.inventorySwap.getValue() ? InventoryUtil.findItemInventorySlot(Items.WIND_CHARGE) : InventoryUtil.findItem(Items.WIND_CHARGE);
        if (slot == -1) {
            return false;
        }
        int oldSlot = mc.player.getInventory().selectedSlot;
        boolean mainHand = mc.player.getMainHandStack().getItem() == Items.WIND_CHARGE;
        float yaw = mc.player.getYaw();
        // 投掷方向由交互包自带的 yaw/pitch 决定，与是否额外发移动朝向包无关：
        // 所以 pitch 恒为 90（正下方），Rotate 只控制要不要再补一条朝向包。
        float pitch = 90.0f;
        if (this.rotate.getValue()) {
            tcp.ROTATION.snapAt(yaw, pitch);
            yaw = tcp.ROTATION.getLastYaw();
            pitch = tcp.ROTATION.getLastPitch();
        }
        try {
            if (!mainHand) {
                if (this.inventorySwap.getValue()) {
                    InventoryUtil.inventorySwap(slot, oldSlot);
                } else {
                    InventoryUtil.switchToSlot(slot);
                }
            }
            final float sendYaw = yaw;
            final float sendPitch = pitch;
            sendSequencedPacket(id -> new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, id, sendYaw, sendPitch));
            EntityUtil.swingHand(Hand.MAIN_HAND, SwingSide.All);
            return true;
        } finally {
            if (!mainHand) {
                if (this.inventorySwap.getValue()) {
                    InventoryUtil.inventorySwap(slot, mc.player.getInventory().selectedSlot);
                } else {
                    InventoryUtil.switchToSlot(oldSlot);
                }
            }
            if (this.rotate.getValue()) {
                tcp.ROTATION.snapBack();
            }
        }
    }
}
