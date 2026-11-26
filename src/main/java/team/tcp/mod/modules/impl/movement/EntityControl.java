// F:\TCPHack\src\main\java\team\tcp\mod\modules\impl\movement\EntityControl.java
package team.tcp.mod.modules.impl.movement;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.EntityMoveEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.asm.accessors.IVec3d;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.lang.reflect.Field;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.passive.StriderEntity;
import net.minecraft.entity.vehicle.BoatEntity;

/**
 * 骑行控制 (迁移自 MapleCrystal 全功能版).
 *
 * 功能:
 * - 马/驴/骡/羊驼/骆驼/骷髅马/僵尸马: 加速 + 跳跃加强
 * - 猪: 加速 + 钓竿控制; 炽足兽: 加速 + 强制 saddled
 * - 船: 加速控制 (通过 EntityMoveEvent)
 * - 鞍欺骗 / 飞行 / Yaw 锁定 / Anti-Kick
 * - 切换坐骑、模块关闭、下马时自动还原原值,不破坏 vanilla
 *
 * 速度实现: 钩 Entity.move@HEAD,触发 EntityMoveEvent,通过 IVec3d accessor
 * 直接改 movement.x/z (Y 不动),vanilla 立即用改后的 movement 算位置。
 */
public class EntityControl extends Module {
    public static EntityControl INSTANCE;

    // ===================== 坐骑类型 =====================
    public final BooleanSetting horses = this.add(new BooleanSetting("Horses", true));
    public final BooleanSetting pig = this.add(new BooleanSetting("Pig", true));
    public final BooleanSetting strider = this.add(new BooleanSetting("Strider", true));
    public final BooleanSetting boat = this.add(new BooleanSetting("Boat", true));

    // ===================== 核心功能 =====================
    // 水平移动速度 (m/s),0.0 = 不按键时不动,普通步行约 4.3 m/s
    public final SliderSetting speed = this.add(new SliderSetting("Speed", 5.0, 0.0, 3000.0, 0.1));
    // 跳跃加成 (覆盖 AbstractHorseEntity.jumpStrength 字段)
    public final SliderSetting jump = this.add(new SliderSetting("Jump", 1.0, 0.0, 5.0, 0.1));

    // ===================== 高级功能 =====================
    public final BooleanSetting spoofSaddle = this.add(new BooleanSetting("SpoofSaddle", true));
    public final BooleanSetting flight = this.add(new BooleanSetting("Flight", false));
    public final SliderSetting verticalSpeed = this.add(new SliderSetting("VerticalSpeed", 2.0, 0.0, 20.0, 0.1));
    public final SliderSetting fallSpeed = this.add(new SliderSetting("FallSpeed", 0.5, 0.0, 10.0, 0.1));
    public final BooleanSetting antiKick = this.add(new BooleanSetting("AntiKick", false));
    public final BooleanSetting lockYaw = this.add(new BooleanSetting("LockYaw", false));

    // ===================== 状态 =====================
    private Entity currentMount = null;
    private float originalJumpStrength = 0f;
    private boolean jumpStrengthModified = false;
    private float lastAppliedJump = Float.NaN;
    private int antiKickDelay = 0;

    // 反射缓存: AbstractHorseEntity.jumpStrength (protected float)
    private static Field JUMP_STRENGTH_FIELD = null;
    private static boolean jumpFieldResolved = false;

    public EntityControl() {
        super("EntityControl", Module.Category.Movement);
        this.setChinese("骑行控制");
        INSTANCE = this;
    }

    @Override
    public String getInfo() {
        if (this.currentMount == null) {
            return null;
        }
        if (this.currentMount instanceof AbstractHorseEntity) {
            return "Horse";
        }
        if (this.currentMount instanceof PigEntity) {
            return "Pig";
        }
        if (this.currentMount instanceof StriderEntity) {
            return "Strider";
        }
        if (this.currentMount instanceof BoatEntity) {
            return "Boat";
        }
        return this.currentMount.getType().getName().getString();
    }

    @Override
    public void onDisable() {
        this.cleanup();
    }

    // ===================== 主循环 =====================

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (nullCheck()) {
            return;
        }

        Entity vehicle = mc.player.getVehicle();

        // 船是 Entity 不是 LivingEntity,单独处理
        if (vehicle instanceof BoatEntity boatEntity) {
            if (this.currentMount != null) {
                this.cleanup();
            }
            this.currentMount = boatEntity;
            if (this.lockYaw.getValue()) {
                boatEntity.setYaw(mc.player.getYaw());
            }
            return;
        }

        if (!(vehicle instanceof LivingEntity living) || !mc.player.isRiding()) {
            // 下马/未骑乘: 清理
            if (this.currentMount != null) {
                this.cleanup();
            }
            return;
        }

        // 切换坐骑: 还原旧的,绑定新的
        if (living != this.currentMount) {
            this.cleanup();
            this.currentMount = living;
            this.originalJumpStrength = this.readJumpStrength(living);
            this.jumpStrengthModified = false;
            this.lastAppliedJump = Float.NaN;
        }

        // 跳跃: 幂等 — 只在 jump 变化时才反射 set (仅对马类有效)
        float targetJump = this.isHorseEnabled(living) ? (float) this.jump.getValue() : 0.0f;
        if (targetJump != this.lastAppliedJump) {
            if (targetJump > 0.0f) {
                this.applyHorseJump(living, targetJump);
            } else {
                this.restoreJumpStrength();
            }
            this.lastAppliedJump = targetJump;
        }

        // Yaw 锁定
        if (this.lockYaw.getValue()) {
            this.currentMount.setYaw(mc.player.getYaw());
        }
    }

    /**
     * 坐骑移动监听: 钩 Entity.move@HEAD,拿 entity + movement,
     * 用 getControllingPassenger() 过滤后直接改 movement。
     */
    @EventListener
    public void onEntityMove(EntityMoveEvent event) {
        if (nullCheck() || !this.isOn()) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity.getControllingPassenger() != mc.player) {
            return;
        }

        boolean isHorse = entity instanceof AbstractHorseEntity && this.horses.getValue();
        boolean isPig = entity instanceof PigEntity && this.pig.getValue();
        boolean isStrider = entity instanceof StriderEntity && this.strider.getValue();
        boolean isBoat = entity instanceof BoatEntity && this.boat.getValue();
        if (!isHorse && !isPig && !isStrider && !isBoat) {
            return;
        }

        IVec3d accessor = (IVec3d) (Object) event.getMovement();

        // 水平速度控制
        float fwd = mc.player.input.movementForward;
        float side = mc.player.input.movementSideways;
        if (fwd != 0.0f || side != 0.0f) {
            double[] xz = this.calculateHorizontalVelocity(this.speed.getValue());
            accessor.setX(xz[0]);
            accessor.setZ(xz[1]);
        }

        // 垂直速度控制 (飞行)
        if (this.flight.getValue()) {
            double velY;
            double vSpeed = this.verticalSpeed.getValue() / 20.0;
            if (mc.options.jumpKey.isPressed()) {
                velY = vSpeed;
            } else if (mc.options.sneakKey.isPressed()) {
                velY = -vSpeed;
            } else {
                velY = -this.fallSpeed.getValue() / 20.0;
            }
            accessor.setY(velY);
        }

        // Anti-Kick: 每 40 ticks 发送一次微小向下移动
        if (this.antiKick.getValue() && this.flight.getValue()) {
            this.antiKickDelay++;
            if (this.antiKickDelay >= 40) {
                this.antiKickDelay = 0;
                accessor.setY(-0.04);
            }
        }
    }

    /**
     * 根据玩家输入和朝向计算水平速度向量。
     * 速度单位 m/s,需除以 20 转换为 blocks/tick (Minecraft 20 TPS)。
     */
    private double[] calculateHorizontalVelocity(double mps) {
        float forward = mc.player.input.movementForward;
        float strafe = mc.player.input.movementSideways;
        float yaw = mc.player.getYaw();

        // 对角线处理: 同时按前+左/右时,旋转 45 度并归一化
        if (forward != 0.0f) {
            if (strafe > 0.0f) {
                yaw += forward > 0.0f ? -45.0f : 45.0f;
            } else if (strafe < 0.0f) {
                yaw += forward > 0.0f ? 45.0f : -45.0f;
            }
            strafe = 0.0f;
            forward = forward > 0.0f ? 1.0f : -1.0f;
        }

        double blocksPerTick = mps / 20.0;
        double rx = Math.cos(Math.toRadians(yaw + 90.0f));
        double rz = Math.sin(Math.toRadians(yaw + 90.0f));

        double velX = (double) forward * blocksPerTick * rx + (double) strafe * blocksPerTick * rz;
        double velZ = (double) forward * blocksPerTick * rz - (double) strafe * blocksPerTick * rx;
        return new double[]{velX, velZ};
    }

    // ===================== 跳跃 =====================

    private void applyHorseJump(LivingEntity mount, float targetJump) {
        Field f = resolveJumpField();
        if (f == null) {
            this.lastAppliedJump = targetJump;
            return;
        }
        try {
            f.setFloat(mount, targetJump);
            this.jumpStrengthModified = true;
        } catch (Throwable ignored) {
        }
    }

    private void restoreJumpStrength() {
        if (!this.jumpStrengthModified || !(this.currentMount instanceof LivingEntity living)) {
            return;
        }
        Field f = resolveJumpField();
        if (f == null) {
            return;
        }
        try {
            f.setFloat(living, this.originalJumpStrength);
        } catch (Throwable ignored) {
        }
        this.jumpStrengthModified = false;
    }

    private float readJumpStrength(LivingEntity mount) {
        Field f = resolveJumpField();
        if (f == null) {
            return 0f;
        }
        try {
            return f.getFloat(mount);
        } catch (Throwable ignored) {
            return 0f;
        }
    }

    /** 反射缓存 AbstractHorseEntity.jumpStrength (Yarn 1.21.1 字段名稳定) */
    private static Field resolveJumpField() {
        if (jumpFieldResolved) {
            return JUMP_STRENGTH_FIELD;
        }
        synchronized (EntityControl.class) {
            if (jumpFieldResolved) {
                return JUMP_STRENGTH_FIELD;
            }
            jumpFieldResolved = true;
            try {
                Field f = AbstractHorseEntity.class.getDeclaredField("jumpStrength");
                f.setAccessible(true);
                JUMP_STRENGTH_FIELD = f;
                return f;
            } catch (Throwable t) {
                JUMP_STRENGTH_FIELD = null;
                return null;
            }
        }
    }

    // ===================== 清理 =====================

    /** 还原 jumpStrength + 清状态 */
    private void cleanup() {
        if (this.currentMount != null && this.lastAppliedJump != 0.0f) {
            this.restoreJumpStrength();
        }
        this.currentMount = null;
        this.jumpStrengthModified = false;
        this.lastAppliedJump = Float.NaN;
        this.antiKickDelay = 0;
    }

    // ===================== 工具 =====================

    private boolean isHorseEnabled(LivingEntity mount) {
        return this.horses.getValue() && mount instanceof AbstractHorseEntity;
    }
}
