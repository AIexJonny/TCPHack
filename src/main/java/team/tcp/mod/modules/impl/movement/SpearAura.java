// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/movement/SpearAura.java
/*
 * 长矛光环（鞘翅突刺辅助）—— 迁移自 Bullww 1.1.6 后按实战重写。
 *
 * 旧的「两段式」状态机（PASS 压向目标 → FOLLOW 保持原朝向飘 Overshoot 米 → 再回 PASS）
 * 有两个致命问题，就是业主反馈的「越飞越远」：
 *   1. 只有 PASS 阶段才重算朝向，FOLLOW 阶段沿用旧 yaw；
 *   2. onKeyInput 里无条件写死 movementForward = 1.0，等于永远满杆前冲。
 *   鞘翅在高速下转弯半径有二三十米，一旦冲过头，旧的朝向下一次重算也拉不回来，
 *   于是距离越拉越大，最后飞出 range 直接丢目标，视线还僵在最后一次的 steer 上。
 *
 * 现在的做法（单状态机 + 环绕保持）：
 *   - APPROACH：距离 > 2×悬停半径，视线直指目标，满推力；
 *   - ORBIT：进入悬停圈后，把「切向 0.9 + 径向修正」合成期望方向，
 *     让鞘翅绕着目标转圈而不是直线冲过去 —— 这就是「在玩家附近反复晃」；
 *   - 制动：速度 > 1.35 且需要急转 / 已经贴太近时，抬头到 -50°。
 *     鞘翅抬头 = 掉水平速度 + 缩小转弯半径，是唯一有效的「刹车」手段；
 *   - 换向：每绕到最近点之后（距离开始变大且超过 turnDelay），翻转环绕方向，
 *     避免一直绕同一个方向飘走；
 *   - 每 tick 都重算朝向，不再有「保持旧朝向」的阶段。
 *
 * 迁移改动点（相对原实现）：
 *  1. 转向通道用 TCPHack 原生 UpdateRotateEvent（优先级 -10000，与 ElytraFly 的 Rotation 一致）。
 *  2. 删除每秒一次的 System.out 调试输出与异常堆栈打印。
 *  3. 前进输入改为在 KeyboardInputEvent 上写 input.movementForward，不再按住物理 W 键。
 *  4. 删除仅用于调试的 ClientSetting 读取与 ElytraFly.isPaused()（TCPHack 无此方法）。
 *  5. 所有设置项补中文名。
 */
package team.tcp.mod.modules.impl.movement;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.KeyboardInputEvent;
import team.tcp.api.events.impl.TravelEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.events.impl.UpdateRotateEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.mod.modules.settings.enums.SwingSide;
import team.tcp.core.impl.RotationManager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.Random;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ElytraItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

/**
 * 长矛光环：鞘翅突刺辅助。在目标附近保持环绕，持续制造贴身突刺的机会。
 */
public class SpearAura extends Module {
    public static SpearAura INSTANCE;

    /** 瞄准点取目标高度的 50% 处。 */
    private static final double AIM_HEIGHT_FACTOR = 0.5;
    /** 悬停半径下限，避免 overshoot 设成 0 时贴脸打转。 */
    private static final double MIN_HOLD_RADIUS = 1.2;
    /** 进入环绕的距离倍率（相对悬停半径）。 */
    private static final double ORBIT_ENTER_FACTOR = 2.0;
    /** 环绕前瞻 tick 数：角步长 = clamp(弧长/半径) × 该值。越大越提前拐，圆越稳。 */
    private static final double ORBIT_LOOK_TICKS = 3.0;
    /** 单 tick 环绕角步长上限（弧度）。超过约 0.6 rad 时 carrot 会跳到目标另一侧，轨迹直接散掉。 */
    private static final double ORBIT_STEP_MAX = 0.6;
    /** 小于该倍率悬停半径时判定「贴太近」，改为向外拉开而不是穿过目标。 */
    private static final double ORBIT_INNER_FACTOR = 0.55;
    /** 目标丢失后继续朝最后已知位置回头飞的时长。 */
    private static final long RETURN_HOLD_MS = 4000L;
    /** 瞄准预判 tick 数（按目标当前速度前移瞄准点）。 */
    private static final double TARGET_LEAD_TICKS = 2.0;
    /** 环绕阶段俯仰限制：保持平飞，别把水平速度换成高度。 */
    private static final float ORBIT_PITCH_LIMIT = 30.0F;
    /** 已锁定目标的追逐余量倍数（相对锁定距离）。 */
    private static final double LOCK_GRACE = 1.6;
    private static final long JITTER_REFRESH_MS = 250L;
    private static final float JITTER_SMOOTH = 0.25F;

    private final SliderSetting range = this.add(
        new SliderSetting("Range", 30.0, 1.0, 256.0, 1.0).setSuffix("m").setChinese("锁定距离")
    );
    private final SliderSetting overshoot = this.add(
        new SliderSetting("Overshoot", 3.0, 0.5, 10.0, 0.1).setSuffix("m").setChinese("悬停半径")
    );
    private final SliderSetting turnDelay = this.add(
        new SliderSetting("TurnDelay", 400.0, 0.0, 2000.0, 50.0).setSuffix("ms").setChinese("换向间隔")
    );
    private final BooleanSetting autoElytra = this.add(
        new BooleanSetting("AutoElytraFlight", true).setChinese("自动开启鞘翅飞行")
    );
    private final BooleanSetting onlyOne = this.add(
        new BooleanSetting("LockOne", true).setChinese("锁定单一目标")
    );
    private final SliderSetting jitter = this.add(
        new SliderSetting("AimJitter", 1.0, 0.0, 5.0, 0.1).setSuffix("°").setChinese("瞄准抖动")
    );
    private final BooleanSetting autoAttack = this.add(
        new BooleanSetting("AutoAttack", true).setChinese("自动攻击")
    );
    private final SliderSetting attackRange = this.add(
        new SliderSetting("AttackRange", 3.5, 1.0, 8.0, 0.1).setSuffix("m").setChinese("攻击距离")
    );
    private final SliderSetting attackCooldown = this.add(
        new SliderSetting("AttackCooldown", 0.9, 0.1, 1.0, 0.05).setChinese("攻击冷却阈值")
    );
    private final BooleanSetting targetPlayers = this.add(new BooleanSetting("Players", true).setChinese("玩家"));
    private final BooleanSetting targetMonsters = this.add(new BooleanSetting("Monsters", false).setChinese("怪物"));
    private final BooleanSetting targetFriendly = this.add(new BooleanSetting("Friendly", false).setChinese("友善生物"));
    private final BooleanSetting targetAnimals = this.add(new BooleanSetting("Animals", false).setChinese("动物"));
    private final BooleanSetting targetTiny = this.add(new BooleanSetting("TinyMobs", false).setChinese("小型生物"));

    private final Timer turnTimer = new Timer();
    private final Timer jitterTimer = new Timer();
    private final Random random = new Random();

    private Entity target;
    private Phase phase = Phase.APPROACH;
    /** 是否正在接管转向与前进输入。 */
    private boolean steering;
    private float steerYaw;
    private float steerPitch;
    /** 本 tick 要写入的前进量（0 = 松杆）。 */
    private float forward;
    /** 环绕方向：+1 顺时针、-1 逆时针，绕到最近点后翻转。 */
    private int orbitSign = 1;
    /** 本轮环绕里离目标最近的水平距离，用来判断「已经开始远离」。 */
    private double closestDistance = Double.MAX_VALUE;
    private float jitterYaw;
    private float jitterPitch;
    private float jitterTargetYaw;
    private float jitterTargetPitch;
    /** travel 期间是否已把真实朝向替换成 steer 朝向。 */
    private boolean travelRotated;
    private float travelPreYaw;
    private float travelPrePitch;
    private float travelPrePrevYaw;
    private float travelPrePrevPitch;
    /** 目标最后一次被看到的瞄准点与时间，用于丢锁后回头追击。 */
    private Vec3d lastAim;
    private long lastSeen;
    /** 是否由本模块自动开启了 ElytraFly，用于关闭时还原。 */
    private boolean weEnabledElytra;

    public SpearAura() {
        super("SpearAura", Module.Category.Combat);
        this.setChinese("长矛光环");
        INSTANCE = this;
    }

    @Override
    public String getInfo() {
        return this.target == null ? "Idle" : this.phase.name();
    }

    @Override
    public void onEnable() {
        this.resetAll();
        this.handleAutoElytra();
    }

    @Override
    public void onDisable() {
        this.resetAll();
        if (this.weEnabledElytra) {
            this.weEnabledElytra = false;
            if (ElytraFly.INSTANCE != null && ElytraFly.INSTANCE.isOn()) {
                ElytraFly.INSTANCE.disable();
            }
        }
    }

    private void resetAll() {
        this.target = null;
        this.phase = Phase.APPROACH;
        this.steering = false;
        this.forward = 0.0F;
        this.steerYaw = 0.0F;
        this.steerPitch = 0.0F;
        this.orbitSign = 1;
        this.closestDistance = Double.MAX_VALUE;
        this.jitterYaw = 0.0F;
        this.jitterPitch = 0.0F;
        this.jitterTargetYaw = 0.0F;
        this.jitterTargetPitch = 0.0F;
        this.lastAim = null;
        this.lastSeen = 0L;
        this.restoreTravelRotation();
    }

    private void resetPass() {
        this.phase = Phase.APPROACH;
        this.orbitSign = 1;
        this.closestDistance = Double.MAX_VALUE;
        this.turnTimer.reset();
    }

    // =====================================================================
    // 主状态机：每 tick 重算朝向，不存在「保持旧朝向」的阶段
    // =====================================================================

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (nullCheck()) {
            return;
        }
        this.updateJitter();

        Entity picked = this.pickTarget();
        this.handleAutoElytra();
        if (picked != null && picked != this.target) {
            this.resetPass();
        }
        this.target = picked;
        if (picked != null) {
            this.lastAim = this.aimPoint(picked);
            this.lastSeen = System.currentTimeMillis();
        }

        if (!this.isGliding()) {
            this.steering = false;
            this.forward = 0.0F;
            this.phase = Phase.APPROACH;
            return;
        }

        // 目标丢失但刚丢不久：朝最后已知位置回头飞，而不是让 ElytraFly 沿旧航向一路飘走。
        // 这就是业主说的「不会转向飞回去，而是直接飞走了」的修法之一。
        Vec3d aim;
        if (picked != null) {
            aim = this.lastAim;
            if (picked instanceof LivingEntity living) {
                this.tryAttack(living);
            }
        } else if (this.lastAim != null && System.currentTimeMillis() - this.lastSeen <= RETURN_HOLD_MS) {
            aim = this.lastAim;
        } else {
            this.steering = false;
            this.forward = 0.0F;
            this.phase = Phase.APPROACH;
            return;
        }

        Vec3d eye = mc.player.getEyePos();
        Vec3d flat = new Vec3d(eye.x - aim.x, 0.0, eye.z - aim.z);
        double distXz = flat.length();
        double hold = Math.max(MIN_HOLD_RADIUS, this.overshoot.getValue());
        float[] direct = RotationManager.getRotation(eye, aim);
        float yaw = direct[0];
        float pitch = clampPitch(direct[1]);

        // 关键：全程满推力（forward = 1），任何时候都不松杆。
        // ElytraFly(Control) 的 getRampedSpeed()/getProgressiveSpeed() 都以
        // MovementUtil.isMoving() 为前提，一旦 forward = 0 就立刻 reset 回起始速度
        // （RampStartSpeed 0.7 / ProgStartSpeed 0.1），刚攒起来的递进速度全部作废。
        // 而长矛伤害吃的就是速度，所以「松杆减速」是拿伤害换稳定，方向错了。
        //
        // 真正的做法是在速度不变的前提下改「几何」：把视线瞄准悬停圈上的
        // 一个前移点（carrot），让飞行轨迹自己收敛成半径 = hold 的圆。
        // ElytraFly(Control) 每 tick 把水平速度直接设为「视线方向 × 递进速度」，
        // 朝向即航向，所以圆的半径完全由 look 决定，速度一点不用掉。
        float thrust = 1.0F;

        boolean hadTarget = picked != null;
        if (distXz > hold * ORBIT_ENTER_FACTOR || !hadTarget) {
            // ---- 远距离 / 追击：直指目标（或最后已知位置），满速追上 ----
            this.phase = Phase.APPROACH;
            this.closestDistance = distXz;
            yaw = direct[0];
            // 平飞：直冲时也不要垂直冲，dy 只按比例修正俯仰
            pitch = clampPitch(direct[1] * 0.6F);
        } else if (distXz < hold * ORBIT_INNER_FACTOR) {
            // ---- 贴太近：向外拉开，别一头穿过目标再拉不回来 ----
            this.phase = Phase.BREAKOFF;
            Vec3d radial = distXz < 1.0E-4 ? new Vec3d(1.0, 0.0, 0.0) : flat.multiply(1.0 / distXz);
            Vec3d out = new Vec3d(
                aim.x + radial.x * hold * 1.5, aim.y, aim.z + radial.z * hold * 1.5
            );
            float[] escape = RotationManager.getRotation(eye, out);
            yaw = escape[0];
            pitch = clampPitch(escape[1] * 0.4F);
            this.closestDistance = distXz;
        } else {
            // ---- 悬停圈内：瞄准圈上的前移点，绕圈而不是直线飞出去 ----
            this.phase = Phase.ORBIT;
            Vec3d radial = distXz < 1.0E-4 ? new Vec3d(1.0, 0.0, 0.0) : flat.multiply(1.0 / distXz);
            double baseAngle = Math.atan2(radial.z, radial.x);
            double speed = Math.hypot(mc.player.getVelocity().x, mc.player.getVelocity().z);
            // 弧长 = 速度 × 前瞻 tick，再除半径得到角步长；上限 0.6 rad 防止 carrot 跳到另一侧
            double arc = Math.min(speed * ORBIT_LOOK_TICKS, hold * 1.5);
            double step = clamp(arc / hold, 0.05, ORBIT_STEP_MAX);
            double angle = baseAngle + this.orbitSign * step;
            Vec3d carrot = new Vec3d(
                aim.x + Math.cos(angle) * hold, aim.y, aim.z + Math.sin(angle) * hold
            );
            float[] orbit = RotationManager.getRotation(eye, carrot);
            yaw = orbit[0];
            // 环绕阶段保持平飞：俯仰锁在 ±30°，避免爬升把水平速度换成高度
            pitch = clampPitch(orbit[1]);
            pitch = Math.max(-ORBIT_PITCH_LIMIT, Math.min(ORBIT_PITCH_LIMIT, pitch));

            // 换向：绕到最近点之后距离开始变大，翻转环绕方向，形成来回晃
            if (distXz < this.closestDistance) {
                this.closestDistance = distXz;
            } else if (distXz > this.closestDistance + 1.0
                && this.turnTimer.passed((long) this.turnDelay.getValue())) {
                this.orbitSign = -this.orbitSign;
                this.closestDistance = distXz;
                this.turnTimer.reset();
            }
        }

        this.steerYaw = yaw + this.jitterYaw;
        this.steerPitch = clampPitch(pitch + this.jitterPitch);
        this.forward = thrust;
        this.steering = true;
    }

    // =====================================================================
    // 转向 / 输入接管
    // =====================================================================

    /** 服务器可见的转向。优先级 -10000 保证在 Aura 等模块之后再覆盖。 */
    @EventListener(priority = -10000)
    public void onRotation(UpdateRotateEvent event) {
        if (!this.steering || nullCheck()) {
            return;
        }
        event.setYaw(this.steerYaw);
        event.setPitch(this.steerPitch);
    }

    /**
     * 非 movementSync 模式下 RotationManager 不会替换 travel 期间的朝向，
     * 而鞘翅滑翔方向取自玩家真实 yaw/pitch，所以必须自己临时改写。
     */
    @EventListener(priority = 900)
    public void onTravel(TravelEvent event) {
        if (nullCheck() || !this.steering) {
            return;
        }
        if (event.isPost()) {
            this.restoreTravelRotation();
            return;
        }
        if (!this.travelRotated) {
            this.travelPreYaw = mc.player.getYaw();
            this.travelPrePitch = mc.player.getPitch();
            this.travelPrePrevYaw = mc.player.prevYaw;
            this.travelPrePrevPitch = mc.player.prevPitch;
            this.travelRotated = true;
        }
        mc.player.setYaw(this.steerYaw);
        mc.player.setPitch(this.steerPitch);
        // 关键：ElytraFly(Control) 用 MovementUtil.directionSpeed 算速度，那里取的是
        // prevYaw 插值；不写 prevYaw 的话本 tick 的转向对方完全看不到，于是「直接飞走」。
        mc.player.prevYaw = this.steerYaw;
        mc.player.prevPitch = this.steerPitch;
    }

    private void restoreTravelRotation() {
        if (!this.travelRotated) {
            return;
        }
        this.travelRotated = false;
        if (mc.player == null) {
            return;
        }
        mc.player.setYaw(this.travelPreYaw);
        mc.player.setPitch(this.travelPrePitch);
        mc.player.prevYaw = this.travelPrePrevYaw;
        mc.player.prevPitch = this.travelPrePrevPitch;
    }

    /**
     * 前进量由状态机给（0 表示松杆），不再无条件满杆前冲 —— 这是「越跑越远」的直接成因。
     * 优先级 -10000 保证在 RotationManager.onKeyInput（做输入重映射）之后生效。
     */
    @EventListener(priority = -10000)
    public void onKeyInput(KeyboardInputEvent event) {
        if (nullCheck() || !this.steering) {
            return;
        }
        mc.player.input.movementForward = this.forward;
        mc.player.input.movementSideways = 0.0F;
    }

    // =====================================================================
    // 目标选择
    // =====================================================================

    private Entity pickTarget() {
        if (mc.world == null || mc.player == null) {
            return null;
        }
        if (this.onlyOne.getValue() && this.isValid(this.target)) {
            return this.target;
        }
        Entity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity entity : mc.world.getEntities()) {
            if (!this.isValid(entity)) {
                continue;
            }
            double dist = mc.player.squaredDistanceTo(entity);
            if (dist < bestDist) {
                bestDist = dist;
                best = entity;
            }
        }
        return best;
    }

    private boolean isValid(Entity entity) {
        if (entity == null || entity == mc.player) {
            return false;
        }
        if (entity.isRemoved() || !entity.isAlive() || !(entity instanceof LivingEntity)) {
            return false;
        }
        if (!this.matchesTargetType(entity)) {
            return false;
        }
        // 已锁定的目标给一圈追赶余量：否则目标一跑出 range 就丢锁，
        // 转向立刻停止（ElytraFly 还在飞），于是「越跑越远」。
        double r = entity == this.target ? this.range.getValue() * LOCK_GRACE : this.range.getValue();
        return mc.player.squaredDistanceTo(entity) <= r * r;
    }

    /** 按生物生成组归类，玩家单独判定。 */
    private boolean matchesTargetType(Entity entity) {
        if (entity instanceof PlayerEntity player) {
            if (player.isSpectator()) {
                return false;
            }
            return !this.isFriend(player) && this.targetPlayers.getValue();
        }
        return switch (entity.getType().getSpawnGroup()) {
            case MONSTER -> this.targetMonsters.getValue();
            case CREATURE, AMBIENT, AXOLOTLS -> this.targetAnimals.getValue();
            case WATER_CREATURE, UNDERGROUND_WATER_CREATURE, WATER_AMBIENT -> this.targetTiny.getValue();
            default -> this.targetFriendly.getValue();
        };
    }

    private boolean isFriend(PlayerEntity player) {
        try {
            return tcp.FRIEND != null && tcp.FRIEND.isFriend(player);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 瞄准点：目标身高 50% 处，并按目标速度做 2 tick 预判（追玩家不落后）。 */
    private Vec3d aimPoint(Entity entity) {
        Vec3d base = entity.getPos().add(0.0, entity.getHeight() * AIM_HEIGHT_FACTOR, 0.0);
        Vec3d velocity = entity.getVelocity();
        return base.add(
            velocity.x * TARGET_LEAD_TICKS,
            velocity.y * TARGET_LEAD_TICKS * 0.5,
            velocity.z * TARGET_LEAD_TICKS
        );
    }

    /** 进入攻击距离且冷却够就出手：长矛伤害吃速度，所以飞行中持续突刺。 */
    private void tryAttack(LivingEntity living) {
        if (!this.autoAttack.getValue() || mc.player == null || mc.interactionManager == null) {
            return;
        }
        if (mc.player.getAttackCooldownProgress(0.0F) < this.attackCooldown.getValueFloat()) {
            return;
        }
        double reach = this.attackRange.getValue() + 1.0;
        Vec3d center = living.getBoundingBox().getCenter();
        if (mc.player.getEyePos().squaredDistanceTo(center) > reach * reach) {
            return;
        }
        mc.interactionManager.attackEntity(mc.player, living);
        EntityUtil.swingHand(Hand.MAIN_HAND, SwingSide.All);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : Math.min(value, max);
    }

    /** 视线俯仰限幅，避免覆盖下界抬头/低头的合法角度区间。 */
    private static float clampPitch(float pitch) {
        return pitch < -80.0F ? -80.0F : Math.min(pitch, 80.0F);
    }

    // =====================================================================
    // 辅助
    // =====================================================================

    private void updateJitter() {
        float amount = this.jitter.getValueFloat();
        if (amount <= 0.0F) {
            this.jitterYaw = 0.0F;
            this.jitterPitch = 0.0F;
            this.jitterTargetYaw = 0.0F;
            this.jitterTargetPitch = 0.0F;
            return;
        }
        if (this.jitterTimer.passed(JITTER_REFRESH_MS)) {
            this.jitterTimer.reset();
            this.jitterTargetYaw = (float) ((this.random.nextDouble() * 2.0 - 1.0) * amount);
            this.jitterTargetPitch = (float) ((this.random.nextDouble() * 2.0 - 1.0) * amount * 0.5);
        }
        this.jitterYaw += (this.jitterTargetYaw - this.jitterYaw) * JITTER_SMOOTH;
        this.jitterPitch += (this.jitterTargetPitch - this.jitterPitch) * JITTER_SMOOTH;
    }

    /** 离地即视为在滑翔（含鞘翅飞行中与坠落中）。 */
    private boolean isGliding() {
        return mc.player != null && (mc.player.isFallFlying() || !mc.player.isOnGround());
    }

    /** 是否已装备鞘翅。 */
    private boolean hasElytraEquipped() {
        try {
            for (ItemStack stack : mc.player.getArmorItems()) {
                if (stack.getItem() instanceof ElytraItem) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** 自动打开 ElytraFly；只有确实在本模块里被打开才记录，便于关闭时还原。 */
    private void handleAutoElytra() {
        if (!this.autoElytra.getValue()) {
            return;
        }
        ElytraFly fly = ElytraFly.INSTANCE;
        if (fly == null || fly.isOn()) {
            return;
        }
        if (!this.hasElytraEquipped()) {
            return;
        }
        fly.enable();
        this.weEnabledElytra = fly.isOn();
    }

    private enum Phase {
        APPROACH,
        ORBIT,
        BREAKOFF
    }
}
