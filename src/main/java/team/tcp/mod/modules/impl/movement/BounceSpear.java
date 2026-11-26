// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/movement/BounceSpear.java
package team.tcp.mod.modules.impl.movement;

import java.util.Locale;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.SendMovementPacketsEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.combat.BounceSpearLogic;
import team.tcp.api.utils.combat.CombatUtil;
import team.tcp.api.utils.combat.SpearUtil;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.AntiCheat;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.tcp;

/**
 * 原地暴击矛（BounceSpear）：原地高频触发长矛暴击，用反作弊的「拉回」当刹车。
 * 与 combat 包的「回弹长矛」（{@code ReboundSpear}，走伪造位移放大伤害）互补：
 * 本模块负责原地高频出手，ReboundSpear 负责单次伤害倍率。
 *
 * <p>原理（与 {@code docs/回弹矛-原理与可行性.md} 一致）：
 * <ol>
 *   <li>滑翔状态下，在<strong>同一个 tick 内</strong>先给服务端一个远超正常滑翔量的位移增量
 *       （默认 1.2 格/刻 ≈ 24 m/s），让服务端的移动校验判定「速度异常」；</li>
 *   <li>紧跟着在同一 tick 内发出攻击包 —— 服务端此时记录的仍是「冲击前」的坐标，
 *       所以命中/距离校验按旧坐标结算，而伤害公式里的速度项已经吃到了这一帧的高速度；</li>
 *   <li>服务端随后发出 {@code PlayerPositionLookS2CPacket} 把我们拉回原位。
 *       这正是我们要的：位置回去了，暴击已经打出去了，于是不必真的飞一趟；</li>
 *   <li>收到拉回包即视为本轮成功，立刻按 {@code Interval} 节拍开始下一轮。</li>
 * </ol>
 *
 * <p>为什么不直接 setVelocity：位移是在 {@code sendMovementPackets()} 里、位置包组装之前
 * 改的（{@link SendMovementPacketsEvent}），这样服务端看到的增量精确等于冲击向量，
 * 不会被 {@code travel()} 的阻尼和碰撞悄悄吃掉；需要时可用「同步速度」把它同时写进速度，
 * 兼容按 {@code getDeltaMovement()} 结算伤害的服务端。
 *
 * <p>安全阀：{@code AntiCheat.移动同步} 开启时本模块直接停摆（位移由别的模块接管）；
 * 连续 {@code 失败上限} 次拿不到拉回会自动关闭并提示调参，避免无意义地刷异常位移。
 */
public class BounceSpear extends Module {

    public static BounceSpear INSTANCE;

    /** 发包顺序：先位移后攻击（吃速度）/ 先攻击后位移（先保证命中）。 */
    public enum Order {
        MoveThenAttack,
        AttackThenMove
    }

    public final EnumSetting<Order> order = this.add(
        new EnumSetting<>("Order", Order.MoveThenAttack).setChinese("发包顺序"));
    public final SliderSetting interval = this.add(
        new SliderSetting("Interval", 300.0, 50.0, 1500.0, 10.0).setSuffix("ms").setChinese("触发间隔"));
    public final SliderSetting burstSpeed = this.add(
        new SliderSetting("BurstSpeed", 1.2, 0.2, 4.0, 0.05).setChinese("冲击速度"));
    public final SliderSetting downBias = this.add(
        new SliderSetting("DownBias", 0.35, 0.0, 2.0, 0.05).setChinese("下压分量"));
    public final SliderSetting range = this.add(
        new SliderSetting("Range", 4.0, 1.0, 6.0, 0.1).setChinese("攻击距离"));
    public final SliderSetting setbackWindow = this.add(
        new SliderSetting("SetbackWindow", 400.0, 100.0, 1500.0, 25.0).setSuffix("ms").setChinese("回弹窗口"));
    public final SliderSetting failLimit = this.add(
        new SliderSetting("FailLimit", 6, 1, 30).setChinese("失败上限"));
    public final SliderSetting driftLimit = this.add(
        new SliderSetting("DriftLimit", 8.0, 2.0, 24.0, 0.5).setChinese("最大漂移"));
    public final BooleanSetting syncVelocity = this.add(
        new BooleanSetting("SyncVelocity", false).setChinese("同步速度"));
    public final BooleanSetting cooldown = this.add(
        new BooleanSetting("Cooldown", false).setChinese("等待攻击冷却"));
    public final BooleanSetting rotate = this.add(
        new BooleanSetting("Rotate", true).setChinese("转头发包"));
    public final BooleanSetting requireSpear = this.add(
        new BooleanSetting("RequireSpear", true).setChinese("仅长矛"));
    public final BooleanSetting requireGliding = this.add(
        new BooleanSetting("RequireGliding", true).setChinese("仅滑翔"));
    public final BooleanSetting autoDisable = this.add(
        new BooleanSetting("AutoDisable", true).setChinese("失败自动关闭"));
    public final BooleanSetting debug = this.add(
        new BooleanSetting("Debug", false).setChinese("调试输出"));

    private final Timer intervalTimer = new Timer();
    private final BounceSpearLogic.SetbackClock setback = new BounceSpearLogic.SetbackClock();

    /** 本轮已经算好冲击向量，等 sendMovementPackets 把它写进位置包。 */
    private boolean armed;
    /** 位置包已经带上冲击位移（MoveThenAttack 需要在包之后补发攻击）。 */
    private boolean moved;
    /** 本轮的攻击还没发（MoveThenAttack）。 */
    private boolean attackPending;
    /** armed 所属的玩家 tick，用于跨 tick 自愈。 */
    private int armedAge = -1;
    /** 暂停到什么时候（漂移硬闸），0 表示不暂停。 */
    private long pauseUntil;

    private PlayerEntity target;
    private double burstX;
    private double burstY;
    private double burstZ;

    private boolean hasSafePos;
    private double safeX;
    private double safeY;
    private double safeZ;

    private PlayerEntity awaitingHit;
    private float expectedHealth = -1.0F;
    /** 等血量变化的截止时间（0 = 不在等待）。 */
    private long hitDeadline;
    private boolean warnedSync;

    private int cycles;
    private int hits;
    private int failCount;

    public BounceSpear() {
        super("BounceSpear", Category.Combat);
        this.setChinese("原地暴击矛");
        INSTANCE = this;
    }

    // =====================================================================
    // 生命周期
    // =====================================================================

    @Override
    public void onEnable() {
        this.reset();
        if (!nullCheck()) {
            this.hasSafePos = true;
            this.safeX = mc.player.getX();
            this.safeY = mc.player.getY();
            this.safeZ = mc.player.getZ();
        }
        this.warnedSync = false;
    }

    @Override
    public void onDisable() {
        this.reset();
        this.cycles = 0;
        this.hits = 0;
        this.failCount = 0;
    }

    private void reset() {
        this.armed = false;
        this.moved = false;
        this.attackPending = false;
        this.armedAge = -1;
        this.target = null;
        this.awaitingHit = null;
        this.expectedHealth = -1.0F;
        this.hitDeadline = 0L;
        this.setback.clear();
        this.intervalTimer.reset();
    }

    @Override
    public String getInfo() {
        return this.cycles <= 0 ? null : this.hits + "/" + this.cycles;
    }

    // =====================================================================
    // 每 tick：判定 + 准备冲击
    // =====================================================================

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (nullCheck() || mc.getNetworkHandler() == null) {
            return;
        }
        // 位移同步开启时移动包被别的模块接管，冲击位移会被抹掉，直接停摆
        if (AntiCheat.INSTANCE.movementSync()) {
            if (!this.warnedSync) {
                this.warnedSync = true;
                this.sendMessage("\u00a7c[回弹矛] \u00a77位移同步已开启，冲击位移会被覆盖，本模块暂停。");
            }
            this.reset();
            return;
        }
        this.warnedSync = false;

        long now = System.currentTimeMillis();
        this.trackHit();
        this.checkSetback(now);

        // 跨 tick 自愈：sendMovementPackets 因故没被调用时，别把 armed 卡住
        if (this.armed && (this.armedAge < 0 || mc.player.age != this.armedAge)) {
            this.armed = false;
            this.attackPending = false;
        }
        if (this.armed) {
            return;
        }
        if (now < this.pauseUntil) {
            return;
        }
        if (!this.intervalTimer.passed((long) this.interval.getValueFloat())) {
            return;
        }
        if (!this.conditionsMet()) {
            return;
        }

        PlayerEntity enemy = CombatUtil.getClosestEnemy(this.range.getValueFloat());
        if (enemy == null) {
            return;
        }
        Vec3d eye = mc.player.getEyePos();
        Vec3d point = MathUtil.getClosestPointToBox(eye, enemy.getBoundingBox());
        if (eye.distanceTo(point) > AntiCheat.INSTANCE.ieRange.getValue()) {
            return;
        }
        if (this.cooldown.getValue() && mc.player.getAttackCooldownProgress(0.5F) < 1.0F) {
            return;
        }

        BounceSpearLogic.Burst burst = BounceSpearLogic.compute(
            mc.player.getX(), mc.player.getY(), mc.player.getZ(),
            point.x, point.y, point.z,
            this.burstSpeed.getValueFloat(), this.downBias.getValueFloat());
        if (burst == null) {
            return;
        }

        this.target = enemy;
        this.burstX = burst.x();
        this.burstY = burst.y();
        this.burstZ = burst.z();
        this.armed = true;
        this.moved = false;
        this.attackPending = this.order.is(Order.MoveThenAttack);
        this.armedAge = mc.player.age;
    }

    private boolean conditionsMet() {
        if (this.requireGliding.getValue() && !mc.player.isFallFlying() && mc.player.isOnGround()) {
            return false;
        }
        if (this.requireSpear.getValue() && !this.holdingSpear()) {
            return false;
        }
        if (this.failCount > 0 && this.hasSafePos) {
            double dx = mc.player.getX() - this.safeX;
            double dy = mc.player.getY() - this.safeY;
            double dz = mc.player.getZ() - this.safeZ;
            double drift = this.driftLimit.getValueFloat();
            if (dx * dx + dy * dy + dz * dz > drift * drift) {
                this.pauseUntil = System.currentTimeMillis() + 1500L;
                this.failCount = 0;
                if (this.debug.getValue()) {
                    this.sendMessage("\u00a77[回弹矛] 累计漂移超过 " + String.format(Locale.ROOT, "%.1f", drift)
                        + " 格且未回弹，暂停 1.5s 重新找位置。");
                }
                return false;
            }
        }
        return true;
    }

    /**
     * 主手是否长矛。跨版本服务端会把长矛下放成「下界合金剑」，
     * 所以这里交给 {@link SpearUtil} 叠 ID / 类名 / 名字 / 专属附魔 / 距离加成五路信号。
     */
    private boolean holdingSpear() {
        return SpearUtil.isSpear(mc.player.getMainHandStack(), "spear,长矛");
    }

    // =====================================================================
    // 时序：位置包组装前写位移，包发完之后补攻击
    // =====================================================================

    /**
     * {@code ClientPlayerEntity.sendMovementPackets()} 的 HEAD 处触发。
     *
     * <p>此时 {@code travel()} 已经跑完、位置包还没组装：把坐标改成「原位 + 冲击向量」，
     * 服务端收到的增量就精确等于冲击量。AttackThenMove 顺序在这里先发攻击（打旧坐标）。
     */
    @EventListener
    public void onSendMovement(SendMovementPacketsEvent event) {
        if (nullCheck() || !this.armed || this.moved) {
            return;
        }
        if (this.order.is(Order.AttackThenMove)) {
            this.attack();
        }
        double x = mc.player.getX() + this.burstX;
        double y = mc.player.getY() + this.burstY;
        double z = mc.player.getZ() + this.burstZ;
        if (!BounceSpearLogic.finite(x, y, z)) {
            this.armed = false;
            this.attackPending = false;
            return;
        }
        mc.player.setPosition(x, y, z);
        if (this.syncVelocity.getValue()) {
            mc.player.setVelocity(this.burstX, this.burstY, this.burstZ);
        }
        this.moved = true;
        if (this.order.is(Order.MoveThenAttack)) {
            return;
        }
        this.completeCycle();
    }

    /** 位置包已经发出去之后（ClientTickEvent 的 Post 在玩家 tick 之后）。 */
    @EventListener
    public void onClientTick(ClientTickEvent event) {
        if (event.isPre() || nullCheck() || !this.attackPending) {
            return;
        }
        this.attack();
        this.completeCycle();
    }

    private void completeCycle() {
        this.armed = false;
        this.moved = false;
        this.attackPending = false;
        this.armedAge = -1;
        this.cycles++;
        this.intervalTimer.reset();
    }

    private void attack() {
        PlayerEntity entity = this.target;
        this.target = null;
        this.attackPending = false;
        if (entity == null || !entity.isAlive() || mc.getNetworkHandler() == null) {
            return;
        }
        Vec3d eye = mc.player.getEyePos();
        Vec3d point = MathUtil.getClosestPointToBox(eye, entity.getBoundingBox());
        if (eye.distanceTo(point) > AntiCheat.INSTANCE.ieRange.getValue()) {
            if (this.debug.getValue()) {
                this.sendMessage("\u00a77[回弹矛] 冲击后超出交互范围，已跳过本次攻击。");
            }
            return;
        }
        boolean turn = this.rotate.getValue() && AntiCheat.INSTANCE.attackRotate.getValue();
        if (turn) {
            tcp.ROTATION.lookAt(point);
        }
        mc.getNetworkHandler().sendPacket(PlayerInteractEntityC2SPacket.attack(entity, mc.player.isSneaking()));
        mc.player.resetLastAttackedTicks();
        EntityUtil.swingHand(Hand.MAIN_HAND, AntiCheat.INSTANCE.attackSwing.getValue());
        if (turn) {
            tcp.ROTATION.snapBack();
        }
        this.awaitingHit = entity;
        this.expectedHealth = entity.getHealth();
        this.hitDeadline = System.currentTimeMillis() + Math.max(1200L, (long) (this.setbackWindow.getValueFloat() * 3.0F));
        this.setback.arm(System.currentTimeMillis());
        if (this.debug.getValue()) {
            this.sendMessage("\u00a77[回弹矛] 冲击 " + String.format(Locale.ROOT, "%.2f", Math.sqrt(
                    this.burstX * this.burstX + this.burstY * this.burstY + this.burstZ * this.burstZ) * 20.0)
                + " m/s，距目标 " + String.format(Locale.ROOT, "%.2f", eye.distanceTo(point)) + " 格");
        }
    }

    // =====================================================================
    // 回弹与命中确认
    // =====================================================================

    /** 服务端拉回就是成功信号：位置回到旧坐标，暴击已经结算过了。 */
    @EventListener
    private void onReceive(PacketEvent.Receive event) {
        if (!(event.getPacket() instanceof PlayerPositionLookS2CPacket)) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean wasWaiting = this.setback.waiting();
        long waited = this.setback.waited(now);
        this.setback.onSetback(now);
        this.failCount = 0;
        this.hasSafePos = false;
        if (wasWaiting && this.debug.getValue()) {
            this.sendMessage("\u00a77[回弹矛] 拉回确认，用时 " + waited + " ms");
        }
    }

    private void checkSetback(long now) {
        if (!this.setback.timedOut(now, (long) this.setbackWindow.getValueFloat())) {
            return;
        }
        this.setback.clear();
        this.failCount++;
        this.awaitingHit = null;
        this.expectedHealth = -1.0F;
        if (!this.hasSafePos && !nullCheck()) {
            this.hasSafePos = true;
            this.safeX = mc.player.getX();
            this.safeY = mc.player.getY();
            this.safeZ = mc.player.getZ();
        }
        if (this.debug.getValue()) {
            this.sendMessage("\u00a74[回弹矛] " + this.setbackWindow.getValueInt() + "ms 内没有拉回（第 "
                + this.failCount + " 次）。可调大「冲击速度」或确认正在滑翔。");
        }
        if (this.autoDisable.getValue() && this.failCount >= this.failLimit.getValueInt()) {
            this.sendMessage("\u00a74[回弹矛] 连续 " + this.failCount + " 次没有拉回，已自动关闭。");
            this.disable();
        }
    }

    /** 客户端血量下降即视为命中（服务端会用 HealthUpdateS2CPacket 同步别人的血量）。 */
    private void trackHit() {
        PlayerEntity entity = this.awaitingHit;
        if (entity == null) {
            return;
        }
        if (entity.isRemoved() || entity.getHealth() <= 0.0F) {
            this.hits++;
            this.awaitingHit = null;
            this.expectedHealth = -1.0F;
            this.hitDeadline = 0L;
            return;
        }
        float health = entity.getHealth();
        if (this.expectedHealth >= 0.0F && health < this.expectedHealth - 1.0E-4F) {
            this.hits++;
            this.expectedHealth = health;
            this.hitDeadline = 0L;
            if (this.debug.getValue()) {
                this.sendMessage("\u00a7a[回弹矛] 命中，剩余 " + String.format(Locale.ROOT, "%.1f", health) + " 血");
            }
            return;
        }
        // 等血量的最长时间：命中确认可能因为网络延迟晚到，超时就不再等，避免把旧血量当成新期望
        if (this.hitDeadline > 0L && System.currentTimeMillis() > this.hitDeadline) {
            this.expectedHealth = health;
            this.hitDeadline = 0L;
        }
    }
}
