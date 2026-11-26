// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/combat/ReboundSpear.java
/*
 * 回弹长矛（拉回矛）
 *
 * 原理（1.21.11「Mounts of Mayhem」长矛 + 1.21.1 服务端移植）：
 *   长矛的伤害不是固定值，服务端在结算命中时会额外读一个「速度」量：
 *   攻击者当前的速度／最近两个位置包之间的位移差。位移差越大，伤害越高。
 *   于是有两种把这个量拉满的办法：
 *
 *   ① 真实高速：开鞘翅平飞（ElytraFly）冲向目标，服务端看到的位置差本来就大。
 *   ② 伪造高速：本模块 Spoof 模式——在攻击包**之前**连发几个位置包，
 *      先原地钉几拍（把服务端记录的「上一个位置」钉死），再一次性跳到远处，
 *      让服务端算出的位移差瞬间变成 SpoofDist 格/tick，随后紧跟攻击包。
 *      服务端随即判定「移动过快」把人拽回（PlayerPositionLookS2CPacket）——
 *      这就是「回弹／拉回」这个名字的由来：位移是假的，伤害是真的。
 *
 *   ③ 蹭拉回：Setback 模式不伪造任何包，只在收到服务端的拉回包之后的一小段时间窗
 *      内出手——那一刻服务端自己算出来的位移差已经被拉回放大过一次，成本最低。
 *
 * 攻击包的顺序是硬要求：PacketEvent.Send 在 ClientConnection.send 的 HEAD 处发布，
 * 所以在监听器里发出去的包一定排在原始攻击包之前。反过来（攻击包先发）就一点用都没有，
 * 这一点和 LagMace 的 fallDistance 完全同理。
 */
package team.tcp.mod.modules.impl.combat;

import team.tcp.tcp;
import team.tcp.core.impl.CommandManager;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.combat.CombatUtil;
import team.tcp.api.utils.combat.SpearUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Locale;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

public class ReboundSpear extends Module {
    public static ReboundSpear INSTANCE;

    // ===== 目标 =====
    private final BooleanSetting playerOnly = this.add(new BooleanSetting("PlayerOnly", true).setChinese("仅玩家"));
    private final SliderSetting range = this.add(new SliderSetting("Range", 8.0, 3.0, 24.0, 0.5).setSuffix("m").setChinese("作用距离"));

    // ===== 物品 =====
    private final BooleanSetting spearOnly = this.add(new BooleanSetting("SpearOnly", true).setChinese("仅长矛"));
    private final StringSetting spearNames = this.add(
        new StringSetting("SpearNames", "spear,矛,lance", () -> this.spearOnly.getValue()).setChinese("长矛关键词")
    );

    // ===== 机制 =====
    private final EnumSetting<Mode> mode = this.add(new EnumSetting<Mode>("Mode", Mode.Auto).setChinese("模式"));
    private final SliderSetting spoofDist = this.add(
        new SliderSetting("SpoofDist", 3.0, 0.5, 32.0, 0.5, this::spoofVisible).setSuffix("m").setChinese("伪造位移")
    );
    private final EnumSetting<Dir> spoofDir = this.add(
        new EnumSetting<Dir>("SpoofDir", Dir.ToTarget, this::spoofVisible).setChinese("伪造方向")
    );
    private final SliderSetting pin = this.add(
        new SliderSetting("Pin", 3.0, 0.0, 8.0, 1.0, this::spoofVisible).setChinese("前置钉包")
    );
    private final BooleanSetting restore = this.add(
        new BooleanSetting("Restore", true, this::spoofVisible).setChinese("补发真实位置")
    );
    private final SliderSetting minSpeed = this.add(
        new SliderSetting("MinSpeed", 1.0, 0.0, 30.0, 0.1, this::speedVisible).setSuffix("m/t").setChinese("速度门槛")
    );
    private final SliderSetting setbackWindow = this.add(
        new SliderSetting("SetbackWindow", 150.0, 0.0, 600.0, 10.0, this::setbackVisible).setSuffix("ms").setChinese("拉回窗口")
    );
    private final SliderSetting cooldown = this.add(
        new SliderSetting("Cooldown", 250.0, 0.0, 2000.0, 25.0).setSuffix("ms").setChinese("冷却")
    );
    private final BooleanSetting airOnly = this.add(new BooleanSetting("AirOnly", false).setChinese("仅空中"));

    // ===== 自动出手 =====
    private final BooleanSetting autoAttack = this.add(new BooleanSetting("AutoAttack", false).setChinese("自动出手"));
    private final SliderSetting attackDelay = this.add(
        new SliderSetting("AttackDelay", 2.0, 1.0, 20.0, 1.0, () -> this.autoAttack.getValue()).setSuffix("t").setChinese("出手间隔")
    );
    private final BooleanSetting charge = this.add(
        new BooleanSetting("Charge", true, () -> this.autoAttack.getValue()).setChinese("先蓄力")
    );
    private final SliderSetting chargeTicks = this.add(
        new SliderSetting("ChargeTicks", 10.0, 0.0, 30.0, 1.0, () -> this.autoAttack.getValue() && this.charge.getValue())
            .setSuffix("t").setChinese("蓄力时长")
    );
    private final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", true, () -> this.autoAttack.getValue()).setChinese("自动转向"));

    // ===== 反馈 =====
    private final BooleanSetting report = this.add(new BooleanSetting("Report", true).setChinese("伤害上报"));
    private final BooleanSetting debug = this.add(new BooleanSetting("Debug", false).setChinese("调试输出"));

    /** 服务端眼中的「上一 tick 位到哪里」，用于估算位移差与速度门槛。 */
    private Vec3d lastSentPos;
    private double perceivedSpeed;
    private long perceivedAt;

    private long lastSpoofAt;
    private long lastAttackAt;
    private boolean restoreQueued;
    private boolean charging;
    private int chargeStart;

    private long setbackAt;
    private double setbackDist;

    private final Deque<PendingHit> pendingHits = new ArrayDeque<PendingHit>();

    public ReboundSpear() {
        super("ReboundSpear", Module.Category.Combat);
        this.setChinese("回弹长矛");
        INSTANCE = this;
    }

    @Override
    public String getInfo() {
        return this.mode.getValue().name() + " " + ReboundSpear.fmt(this.speed());
    }

    @Override
    public void onEnable() {
        this.reset();
    }

    @Override
    public void onDisable() {
        this.reset();
    }

    private void reset() {
        this.lastSentPos = null;
        this.perceivedSpeed = 0.0;
        this.lastSpoofAt = 0L;
        this.restoreQueued = false;
        this.charging = false;
        this.pendingHits.clear();
    }

    // =====================================================================
    // 设置项显隐
    // =====================================================================

    private boolean spoofVisible() {
        return this.mode.is(Mode.Spoof) || this.mode.is(Mode.Auto);
    }

    private boolean speedVisible() {
        return this.mode.is(Mode.Elytra) || this.mode.is(Mode.Auto);
    }

    private boolean setbackVisible() {
        return this.mode.is(Mode.Setback) || this.mode.is(Mode.Auto);
    }

    // =====================================================================
    // 发包监听：一个负责量速度，一个负责在攻击前插队伪造
    // =====================================================================

    @EventListener(priority = 200)
    public void onPacketSend(PacketEvent.Send event) {
        if (ReboundSpear.nullCheck()) {
            return;
        }
        Packet<?> packet = event.getPacket();

        // ① 所有位置包都过一遍：算出服务端会看到的位移差
        if (packet instanceof PlayerMoveC2SPacket move && move.changesPosition()) {
            Vec3d sent = new Vec3d(move.getX(mc.player.getX()), move.getY(mc.player.getY()), move.getZ(mc.player.getZ()));
            if (this.lastSentPos != null) {
                this.perceivedSpeed = this.lastSentPos.distanceTo(sent);
                this.perceivedAt = System.currentTimeMillis();
            }
            this.lastSentPos = sent;
            return;
        }

        // ② 攻击包：在它真正写出之前插队
        if (event.isCancelled() || !(packet instanceof PlayerInteractEntityC2SPacket interact)) {
            return;
        }
        if (ReboundSpear.getInteractType(interact) != PlayerInteractEntityC2SPacket.InteractType.ATTACK) {
            return;
        }
        Entity target = ReboundSpear.getEntity(interact);
        if (target == null || target == mc.player || !this.validTarget(target) || !this.canAct()) {
            return;
        }
        this.recordHit(target);
        if (this.shouldSpoof()) {
            this.sendSpoof(target);
        }
    }

    /** 记录服务端自己拉回我们的时刻：Setback 模式就靠它抓窗口。 */
    @EventListener
    public void onPacketReceive(PacketEvent.Receive event) {
        if (mc.player == null || !(event.getPacket() instanceof PlayerPositionLookS2CPacket packet)) {
            return;
        }
        Vec3d from = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        Vec3d to = new Vec3d(packet.getX(), packet.getY(), packet.getZ());
        this.setbackAt = System.currentTimeMillis();
        this.setbackDist = from.distanceTo(to);
        if (this.debug.getValue()) {
            this.tell("§7反作弊拉回 §f" + ReboundSpear.fmt(this.setbackDist) + " §7格"
                + (this.inSetbackWindow() ? " §a→ 可以出手" : ""));
        }
    }

    // =====================================================================
    // 每个 tick：补发真实位置 / 上报伤害 / 自动出手
    // =====================================================================

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (event.isPost() || ReboundSpear.nullCheck()) {
            return;
        }
        if (this.restoreQueued) {
            this.restoreQueued = false;
            this.sendPos(this.realPos());
        }
        this.flushReports();
        if (this.autoAttack.getValue()) {
            this.doAutoAttack();
        }
    }

    // =====================================================================
    // 加伤核心
    // =====================================================================

    private boolean shouldSpoof() {
        long now = System.currentTimeMillis();
        if (now - this.lastSpoofAt < (long)this.cooldown.getValue()) {
            return false;
        }
        if (this.airOnly.getValue() && mc.player.isOnGround()) {
            return false;
        }
        return switch (this.mode.getValue()) {
            case Spoof -> true;
            // 自动：已经够快（或在拉回窗口里）就不再多发一个包，把风险留给反作弊自己
            case Auto -> !this.inSetbackWindow() && this.speed() < this.minSpeed.getValue();
            case Setback, Elytra -> false;
        };
    }

    /**
     * 伪造一段「被拉回」的位移。
     *
     * <p>水平（ToTarget / Look / Back）：钉包 → 跳到远处 → 攻击包（本方法返回后由事件继续发出）
     * → 下一 tick 补发真实位置。最后一个位置包与攻击包之间是一段假的高速位移。
     *
     * <p>垂直（Up）：钉包 → 抬到高处 → 落回原地 → 攻击包。
     * 这一支是为了兼容「服务端按 fallDistance 而不是水平速度算加成」的实现，
     * 顺序与 MaceSpoof / LagMace 完全一致：最后一个包必须比前一个低。
     */
    private void sendSpoof(Entity target) {
        Vec3d base = this.realPos();
        double dist = this.spoofDist.getValue();
        int pins = Math.max(0, this.pin.getValueInt());

        if (this.spoofDir.is(Dir.Up)) {
            for (int i = 0; i < pins; i++) {
                this.sendPos(base);
            }
            this.sendPos(base.add(0.0, dist, 0.0));
            this.sendPos(base);
            this.lastSpoofAt = System.currentTimeMillis();
            if (this.debug.getValue()) {
                this.tell("§b垂直伪造 §f" + ReboundSpear.fmt(dist) + " §7格（落差）");
            }
            return;
        }

        Vec3d dir = this.spoofDirection(target);
        if (dir.lengthSquared() < 1.0E-6) {
            return;
        }
        Vec3d far = base.add(dir.normalize().multiply(dist));
        for (int i = 0; i < pins; i++) {
            this.sendPos(base);
        }
        this.sendPos(far);
        this.lastSpoofAt = System.currentTimeMillis();
        if (this.restore.getValue()) {
            this.restoreQueued = true;
        }
        if (this.debug.getValue()) {
            this.tell("§b伪造位移 §f" + ReboundSpear.fmt(dist) + " §7格 §8("
                + this.spoofDir.getValue().name() + ")，补发真实位置=" + this.restore.getValue());
        }
    }

    private Vec3d spoofDirection(Entity target) {
        Vec3d look = this.lookHorizontal();
        return switch (this.spoofDir.getValue()) {
            case ToTarget -> {
                Vec3d delta = new Vec3d(target.getX() - mc.player.getX(), 0.0, target.getZ() - mc.player.getZ());
                yield delta.lengthSquared() < 1.0E-4 ? look : delta;
            }
            case Look -> look;
            case Back -> look.multiply(-1.0);
            case Up -> Vec3d.ZERO;
        };
    }

    private Vec3d lookHorizontal() {
        double yaw = Math.toRadians(mc.player.getYaw());
        return new Vec3d(-Math.sin(yaw), 0.0, Math.cos(yaw));
    }

    private void sendPos(Vec3d pos) {
        if (mc.getNetworkHandler() == null) {
            return;
        }
        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(pos.x, pos.y, pos.z, false));
    }

    private Vec3d realPos() {
        return new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    // =====================================================================
    // 自动出手
    // =====================================================================

    private void doAutoAttack() {
        long now = System.currentTimeMillis();
        if (now - this.lastAttackAt < (long)this.attackDelay.getValue() * 50L) {
            return;
        }
        if (this.airOnly.getValue() && mc.player.isOnGround()) {
            this.stopCharge();
            return;
        }
        // Setback / Elytra 模式必须等到条件成立才出手；Spoof / Auto 随时可以自己造条件
        if (!this.autoReady()) {
            this.stopCharge();
            return;
        }
        Entity target = this.findTarget();
        if (target == null) {
            this.stopCharge();
            return;
        }
        if (this.charge.getValue() && !this.chargeReady()) {
            this.tickCharge();
            return;
        }
        this.charging = false;
        if (this.rotate.getValue()) {
            tcp.ROTATION.lookAt(MathUtil.getClosestPointToBox(mc.player.getEyePos(), target.getBoundingBox()));
        }
        // 攻击包发出去会重新进入 onPacketSend，伪造位移在那里插队，顺序天然正确
        mc.getNetworkHandler().sendPacket(PlayerInteractEntityC2SPacket.attack(target, mc.player.isSneaking()));
        mc.player.swingHand(Hand.MAIN_HAND);
        this.lastAttackAt = now;
        if (this.rotate.getValue()) {
            tcp.ROTATION.snapBack();
        }
    }

    private boolean autoReady() {
        return switch (this.mode.getValue()) {
            case Spoof -> true;
            case Setback -> this.inSetbackWindow();
            case Elytra -> this.speed() >= this.minSpeed.getValue();
            case Auto -> this.inSetbackWindow() || this.speed() >= this.minSpeed.getValue();
        };
    }

    /** 右键蓄力：服务端的长矛要先按住使用键充满，突刺才有加成。 */
    private void tickCharge() {
        if (!this.charging) {
            this.charging = true;
            this.chargeStart = mc.player.getItemUseTime();
        }
        if (this.chargeReady()) {
            return;
        }
        if (mc.player.getItemUseTime() <= 0 || mc.player.getItemUseTime() - this.chargeStart > 200) {
            mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
            this.chargeStart = 0;
        }
    }

    private boolean chargeReady() {
        return mc.player.isUsingItem() && mc.player.getItemUseTime() >= (int)this.chargeTicks.getValue();
    }

    private void stopCharge() {
        if (!this.charging) {
            return;
        }
        this.charging = false;
        if (mc.player.isUsingItem() && mc.interactionManager != null) {
            mc.interactionManager.stopUsingItem(mc.player);
        }
    }

    // =====================================================================
    // 目标 / 物品
    // =====================================================================

    private Entity findTarget() {
        Entity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity entity : tcp.THREAD.getEntities()) {
            if (!this.validTarget(entity)) {
                continue;
            }
            double dist = mc.player.getEyePos().distanceTo(MathUtil.getClosestPointToBox(mc.player.getEyePos(), entity.getBoundingBox()));
            if (dist < bestDist) {
                bestDist = dist;
                best = entity;
            }
        }
        return best;
    }

    private boolean validTarget(Entity entity) {
        if (entity == null || entity == mc.player || entity.isRemoved() || !entity.isAlive()) {
            return false;
        }
        if (this.playerOnly.getValue() && !(entity instanceof PlayerEntity)) {
            return false;
        }
        if (entity instanceof PlayerEntity player && tcp.FRIEND != null && tcp.FRIEND.isFriend(player)) {
            return false;
        }
        if (!CombatUtil.isValid(entity)) {
            return false;
        }
        double dist = mc.player.getEyePos().distanceTo(MathUtil.getClosestPointToBox(mc.player.getEyePos(), entity.getBoundingBox()));
        return dist <= this.range.getValue();
    }

    private boolean canAct() {
        return !this.spearOnly.getValue() || this.isSpear(mc.player.getMainHandStack());
    }

    /**
     * 长矛识别：统一走 {@link SpearUtil} 的多路信号（ID / 类名 / 名字 / 专属附魔 / 距离加成）。
     * 跨版本服务端把长矛伪装成下界合金剑时，只有附魔与距离加成这两路能认出来。
     */
    private boolean isSpear(ItemStack stack) {
        return SpearUtil.isSpear(stack, this.spearNames.getValue());
    }

    // =====================================================================
    // 速度 / 拉回窗口 / 伤害上报
    // =====================================================================

    private double speed() {
        return System.currentTimeMillis() - this.perceivedAt > 150L ? 0.0 : this.perceivedSpeed;
    }

    private boolean inSetbackWindow() {
        return System.currentTimeMillis() - this.setbackAt <= (long)this.setbackWindow.getValue();
    }

    private void recordHit(Entity target) {
        if (!this.report.getValue() || !(target instanceof LivingEntity living)) {
            return;
        }
        long now = System.currentTimeMillis();
        this.pendingHits.removeIf(hit -> now - hit.at > 3000L);
        this.pendingHits.addLast(new PendingHit(living, living.getHealth() + living.getAbsorptionAmount(), now, this.speed()));
    }

    private void flushReports() {
        if (this.pendingHits.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        Iterator<PendingHit> iterator = this.pendingHits.iterator();
        while (iterator.hasNext()) {
            PendingHit hit = iterator.next();
            if (now - hit.at < 250L) {
                continue;
            }
            iterator.remove();
            float after = hit.entity.getHealth() + hit.entity.getAbsorptionAmount();
            float damage = hit.before - after;
            if (!this.report.getValue()) {
                continue;
            }
            if (damage <= 0.01F && !this.debug.getValue()) {
                continue;
            }
            String result = damage > 0.01F ? "§a伤害 §f" + ReboundSpear.fmt(damage) : "§7无伤害";
            this.tell("§b[长矛] " + result + " §8| §7位移差 §f" + ReboundSpear.fmt(hit.speed)
                + " §8| §7目标剩 §f" + ReboundSpear.fmt(Math.max(0.0F, after)));
        }
    }

    private void tell(String message) {
        CommandManager.sendMessage(message);
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    // =====================================================================
    // 解包静态工具：直接复用 Criticals 里已经跑通的 handler 版本
    // （不要自己 write/readEnumConstant，包体格式与服务端版本不一致时会读错）
    // =====================================================================

    public static Entity getEntity(PlayerInteractEntityC2SPacket packet) {
        return Criticals.getEntity(packet);
    }

    public static PlayerInteractEntityC2SPacket.InteractType getInteractType(PlayerInteractEntityC2SPacket packet) {
        return Criticals.getInteractType(packet);
    }

    private static final class PendingHit {
        private final LivingEntity entity;
        private final float before;
        private final long at;
        private final double speed;

        private PendingHit(LivingEntity entity, float before, long at, double speed) {
            this.entity = entity;
            this.before = before;
            this.at = at;
            this.speed = speed;
        }
    }

    public enum Mode {
        /** 每次攻击前伪造一段大位移（最通用，包最多）。 */
        Spoof,
        /** 不伪造，只在服务端拉回后的窗口内出手（最省包）。 */
        Setback,
        /** 不伪造，只在平飞速度过门槛时出手。 */
        Elytra,
        /** 自动：够快就不伪造，不够快才伪造。 */
        Auto
    }

    public enum Dir {
        ToTarget,
        Look,
        Up,
        Back
    }
}
