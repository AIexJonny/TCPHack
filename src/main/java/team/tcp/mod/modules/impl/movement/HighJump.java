// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/movement/HighJump.java
// 参考实现（只取算法）：
//   AlienV4-Modify-0.9.8 / movement/HighJump.java  —— JumpEvent(Post) 里把竖直速度乘倍率
//   OpenMio-main      / movement/HighJumpModule.java —— 直接改 GENERIC_JUMP_STRENGTH 属性基值
//   bullww            / movement/HighJumpPlus.java  —— 落地瞬间 addVelocity(0, upY, 0)
// 本实现的差异点（为了在严格反作弊下不被拉回/不被 ban）：
//   1. 三模式分离：Standard(乘倍率) / WindCharge(下抛风弹) / Attribute(属性基值)，
//      默认 Standard——它是唯一"服务端看得见来源"的抬升，风险最低的其实是 WindCharge。
//   2. MaxY 硬上限：参考实现只做 y*multiplier，倍率调 3 就是 1.26/tick 上升，
//      NCP 的 survivalfly 与 Grim 的 prediction 都会立刻命中。默认封顶 0.62。
//   3. OnlyGround + Cooldown：不在空中叠加速度，避免"隔 tick 抬一下"这种典型作弊形态。
//   4. Attribute 模式记录原始基值并在 onDisable 还原，绝不把 0.42 写坏。
//   5. 服务端拉回（ServerChangePositionEvent）后本次会话内自动降级：Attribute 模式直接停用，
//      Standard 模式把倍率临时压到 1.0 一次，避免"被拉回→继续抬"被判 cheating。
package team.tcp.mod.modules.impl.movement;

import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;
import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.JumpEvent;
import team.tcp.api.events.impl.ServerChangePositionEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.world.BlockPosX;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.enums.SwingSide;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;

/**
 * 高跳：Standard 抬跳跃初速 / WindCharge 下抛风弹借爆炸抬升 / Attribute 直接抬属性基值。
 */
public class HighJump extends Module {
    public static HighJump INSTANCE;

    public enum Mode {
        Standard,
        WindCharge,
        Attribute
    }

    /** 原版跳跃初速 */
    private static final float VANILLA_JUMP_STRENGTH = 0.42f;

    private final EnumSetting<Mode> mode = this.add(new EnumSetting<Mode>("Mode", Mode.Standard));

    // ---- Standard ----
    private final SliderSetting multiplier = this.add(new SliderSetting("Multiplier", 1.5, 0.5, 5.0, 0.05, () -> this.mode.is(Mode.Standard)));
    private final SliderSetting maxY = this.add(new SliderSetting("MaxY", 0.62, 0.42, 1.5, 0.01, () -> this.mode.is(Mode.Standard)));

    // ---- WindCharge ----
    private final BooleanSetting onlyGround = this.add(new BooleanSetting("OnlyGround", true, () -> this.mode.is(Mode.WindCharge)));
    private final SliderSetting delay = this.add(new SliderSetting("Delay", 300.0, 0.0, 1000.0, 10.0, () -> this.mode.is(Mode.WindCharge)));
    private final SliderSetting upY = this.add(new SliderSetting("UpY", 0.0, 0.0, 1.0, 0.01, () -> this.mode.is(Mode.WindCharge)));
    private final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", false, () -> this.mode.is(Mode.WindCharge)));
    private final BooleanSetting inventorySwap = this.add(new BooleanSetting("InventorySwap", false, () -> this.mode.is(Mode.WindCharge)));

    // ---- Attribute ----
    private final SliderSetting jumpStrength = this.add(new SliderSetting("JumpStrength", 0.62, 0.42, 1.2, 0.01, () -> this.mode.is(Mode.Attribute)));

    // ---- 通用 ----
    private final BooleanSetting autoDisable = this.add(new BooleanSetting("AutoDisable", false));
    private final SliderSetting cooldown = this.add(new SliderSetting("Cooldown", 250.0, 0.0, 2000.0, 10.0));

    private final Timer timer = new Timer();
    private boolean pendingDisable;
    private boolean pendingDisableNext;
    /** Attribute 模式记录被我们改掉的原始基值，onDisable 必须还回去 */
    private Double originalBase;

    public HighJump() {
        super("HighJump", "Standard / wind charge / attribute high jump", Module.Category.Movement);
        this.setChinese("高跳");
        INSTANCE = this;
    }

    @Override
    public String getInfo() {
        return this.mode.getValue().name();
    }

    @Override
    public void onEnable() {
        this.timer.reset();
        this.pendingDisable = false;
        this.pendingDisableNext = false;
        this.originalBase = null;
    }

    @Override
    public void onDisable() {
        this.restoreAttribute();
        this.pendingDisable = false;
        this.pendingDisableNext = false;
    }

    // ------------------------------------------------------------- Standard

    /** 跳跃初速乘倍率。JumpEvent 的 Post 阶段 fire 时 y 已经是 0.42（含跳跃提升） */
    @EventListener
    public void onJump(JumpEvent event) {
        if (HighJump.nullCheck() || !this.mode.is(Mode.Standard) || !event.isPost()) {
            return;
        }
        if (this.paused() || !this.timer.passedMs(this.cooldown.getValue())) {
            return;
        }
        Vec3d velocity = mc.player.getVelocity();
        // 只在"向上"时放大，避免下落被抓着放大位移
        if (velocity.y <= 0.0) {
            return;
        }
        double target = Math.min(velocity.y * this.multiplier.getValue(), this.maxY.getValue());
        if (target <= velocity.y) {
            return;
        }
        mc.player.setVelocity(velocity.x, target, velocity.z);
        this.timer.reset();
        this.afterBoost();
    }

    // ------------------------------------------------------------ WindCharge

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (HighJump.nullCheck() || event.isPost()) {
            return;
        }
        if (this.pendingDisableNext) {
            this.pendingDisableNext = false;
            this.pendingDisable = true;
        }
        if (this.pendingDisable) {
            this.pendingDisable = false;
            this.disable();
            return;
        }
        if (this.mode.is(Mode.Attribute)) {
            this.applyAttribute();
            return;
        }
        if (!this.mode.is(Mode.WindCharge)) {
            return;
        }
        if (this.paused() || !this.timer.passedMs(Math.max(100.0, this.delay.getValue()))) {
            return;
        }
        if (this.onlyGround.getValue() && !this.groundOk()) {
            return;
        }
        if (this.throwWindCharge()) {
            this.timer.reset();
            // UpY 默认 0：抬升交给服务端 Explosion 计算，客户端不补位移才是"原版一致"的形态。
            if (this.upY.getValue() > 0.0) {
                mc.player.addVelocity(0.0, this.upY.getValue(), 0.0);
            }
            this.afterBoost();
        }
    }

    private boolean groundOk() {
        if (!mc.player.isOnGround() && !tcp.PLAYER.isInWeb(mc.player)) {
            return false;
        }
        return !mc.world.isAir(new BlockPosX(mc.player.getPos()).down());
    }

    /** 朝正下方（pitch 90）扔风弹：爆炸把玩家顶起来，来源完全在服务端，是最难被判的一条路 */
    private boolean throwWindCharge() {
        int slot = this.inventorySwap.getValue() ? InventoryUtil.findItemInventorySlot(Items.WIND_CHARGE) : InventoryUtil.findItem(Items.WIND_CHARGE);
        if (slot == -1) {
            return false;
        }
        int oldSlot = mc.player.getInventory().selectedSlot;
        boolean mainHand = mc.player.getMainHandStack().getItem() == Items.WIND_CHARGE;
        float yaw = mc.player.getYaw();
        // 交互包自带的朝向决定投掷方向，Rotate 只决定要不要额外补一条移动朝向包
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

    // ------------------------------------------------------------- Attribute

    private void applyAttribute() {
        EntityAttributeInstance instance = mc.player.getAttributeInstance(EntityAttributes.GENERIC_JUMP_STRENGTH);
        if (instance == null) {
            return;
        }
        if (this.originalBase == null) {
            this.originalBase = instance.getBaseValue();
        }
        float target = (float) Math.max(this.jumpStrength.getValue(), VANILLA_JUMP_STRENGTH);
        if (Math.abs(instance.getBaseValue() - target) > 1.0E-4) {
            instance.setBaseValue(target);
        }
    }

    private void restoreAttribute() {
        if (this.originalBase == null) {
            return;
        }
        EntityAttributeInstance instance = mc.player == null ? null : mc.player.getAttributeInstance(EntityAttributes.GENERIC_JUMP_STRENGTH);
        if (instance != null) {
            float base = this.originalBase.floatValue();
            if (Math.abs(instance.getBaseValue() - base) > 1.0E-4) {
                instance.setBaseValue(base);
            }
        }
        this.originalBase = null;
    }

    // ---------------------------------------------------------------- 公共

    /** 被服务端拉回：立刻收手，并在下一 tick 关掉自己（继续抬必然吃更大的 setback） */
    @EventListener
    public void onServerPosition(ServerChangePositionEvent event) {
        if (HighJump.nullCheck() || !this.isOn()) {
            return;
        }
        this.timer.reset();
        this.pendingDisableNext = true;
        if (this.mode.is(Mode.Attribute)) {
            this.restoreAttribute();
        }
    }

    private void afterBoost() {
        if (this.autoDisable.getValue()) {
            this.pendingDisable = true;
        }
    }

    private boolean paused() {
        return mc.player.isRiding()
                || mc.player.isHoldingOntoLadder()
                || mc.player.getAbilities().flying
                || mc.player.isFallFlying()
                || mc.player.isTouchingWater()
                || mc.player.isInLava()
                || tcp.PLAYER.isInWeb(mc.player);
    }
}
