// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/player/VoidMace.java
// 迁移自 AlienV4-Modify-0.9.8：dev.luminous.mod.modules.impl.player.VoidMace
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
import team.tcp.api.utils.math.MathUtil;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.combat.Aura;
import team.tcp.mod.modules.impl.combat.Criticals;
import team.tcp.mod.modules.settings.enums.SwingSide;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.PositionAndOnGround;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

public class VoidMace extends Module {
    public static VoidMace INSTANCE;

    // 模式切换：DoublePacket = 同 tick 背靠背双包；Legacy = 原等待型（虚空滞留 + Timer 加速）
    private final EnumSetting<VoidMace.Mode> mode = this.add(new EnumSetting<>("Mode", VoidMace.Mode.DoublePacket));

    // —— 两种模式共用设置 ——
    private final SliderSetting voidY = this.add(new SliderSetting("VoidY", -100.0, -300.0, -50.0, 1.0));
    // 回位高度：回 y + returnLift。设 1.5 可确保脚底悬空、服务端不判定落地（onGround 不置 true），fallDistance 不清零
    private final SliderSetting returnLift = this.add(new SliderSetting("ReturnLift", 1.5, 0.5, 3.0, 0.1));
    private final SliderSetting attackPackets = this.add(new SliderSetting("AttackPackets", 3.0, 1.0, 10.0, 1.0));
    private final SliderSetting cycleDelay = this.add(new SliderSetting("CycleDelay", 0.0, 0.0, 1000.0, 50.0));
    private final BooleanSetting requireMace = this.add(new BooleanSetting("RequireMace", true));
    private final BooleanSetting requireAura = this.add(new BooleanSetting("RequireAura", true));
    private final SliderSetting attackRange = this.add(new SliderSetting("AttackRange", 6.0, 1.0, 10.0, 0.1));
    private final SliderSetting wallRange = this.add(new SliderSetting("WallRange", 5.5, 0.0, 8.0, 0.1));
    private final BooleanSetting swing = this.add(new BooleanSetting("Swing", true));
    // 被蜘蛛网粘住时先发「出网包」脱离网内减速，再走虚空穿梭（仅 DoublePacket 模式生效）
    private final BooleanSetting antiWeb = this.add(new BooleanSetting("AntiWeb", true));
    // 出网抬升高度：需足以让身体完全脱离网区。默认 2.2 可覆盖两格高的蜘蛛网
    private final SliderSetting antiWebLift = this.add(new SliderSetting("AntiWebLift", 2.2, 1.0, 3.0, 0.1, () -> this.antiWeb.getValue()));
    // 视角锁定：瞬移时只发包、不更新客户端坐标，镜头钉在原地，视觉上只剩「原地挥锤」（配合 FallHeight=0 消除摔落震动）
    private final BooleanSetting viewLock = this.add(new BooleanSetting("ViewLock", false));
    // burrow 绕过：被实心方块卡住（下半身在黑曜石内）时先发「出洞包」抬升出方块，再走虚空穿梭（仅 DoublePacket 模式生效）
    private final BooleanSetting burrowBypass = this.add(new BooleanSetting("BurrowBypass", false));
    // 出洞抬升高度：需足以让脚底越过方块顶面（默认 1.5 可清出 1 格高 burrow）
    private final SliderSetting burrowLift = this.add(new SliderSetting("BurrowLift", 1.5, 1.0, 3.0, 0.1, () -> this.burrowBypass.getValue()));
    // 打完自动回洞：攻击后补发「回洞包」回 burrow 原位，尝试仅在攻击瞬间出洞（是否被顶出取决于服端行为）
    private final BooleanSetting autoReburrow = this.add(new BooleanSetting("AutoReburrow", false, () -> this.burrowBypass.getValue()));
    // 调试日志：打印发包内容/回弹信息，方便在服上观察行为
    private final BooleanSetting debugLog = this.add(new BooleanSetting("DebugLog", false));
    // 缓降(缓慢下落)处理：开启后处于缓降时改用渐进下坠，避免大跳变瞬移被服务端回滚导致卡虚空
    private final BooleanSetting slowFallFix = this.add(new BooleanSetting("SlowFallFix", false));
    // 渐进下坠深度（格）：到深度后回位攻击。缓降时服务端查封大跳变、限速 ~0.5 格/tick，以此逐格下坠累计 fallDistance
    private final SliderSetting gradualFall = this.add(new SliderSetting("GradualFall", 15.0, 5.0, 100.0, 1.0, () -> this.slowFallFix.getValue()));

    // 鬼手：主手不是重锤、但快捷栏里有重锤时，攻击的那一瞬间自动切到重锤，发完攻击包立刻切回原槽位。
    // 切与切回都在同一个 tick 内完成，客户端全程显示原物品，因此对手与本地视角都看不到切手动作。
    // 关闭后恢复原行为：必须手持重锤才工作。
    private final BooleanSetting ghostHand = this.add(new BooleanSetting("GhostHand", false).setChinese("鬼手"));
    // 重锤暴击冷却：服端给重锤暴击加了 1.8s 冷却。冷却未到时本模块完全不动（不瞬移、不发任何位移包），
    // 避免空耗发包、也避免被反作弊盯上。设为 0 即关闭该限制。
    private final SliderSetting critCooldown = this.add(new SliderSetting("CritCooldown", 1.8, 0.0, 5.0, 0.1).setSuffix("s").setChinese("暴击冷却"));
    // 光环联动：把「手持重锤发出的其它攻击」（杀戮光环的普通攻击、手动点击）也计入暴击冷却。
    // 与 Aura 同开时尤其重要 —— 否则 Aura 打掉的暴击冷却本模块并不知情，
    // 会在冷却未过时白走一轮虚空流程、打出一发被服务端吃掉的暴击。
    private final BooleanSetting auraSync = this.add(new BooleanSetting("AuraSync", true).setChinese("光环联动"));

    // —— Legacy（原等待型）专属设置：仅该模式显示 ——
    private final SliderSetting timerSpeed = this.add(new SliderSetting("TimerSpeed", 5.2, 1.0, 10.0, 0.1, () -> this.mode.is(VoidMace.Mode.Legacy)));
    private final SliderSetting fallTime = this.add(new SliderSetting("FallTime", 300.0, 50.0, 1000.0, 50.0, () -> this.mode.is(VoidMace.Mode.Legacy)));

    // Legacy 模式状态
    private double originalX;
    private double originalY;
    private double originalZ;
    private boolean timerActive = false;
    private VoidMace.VoidPhase voidPhase = VoidMace.VoidPhase.IDLE;
    private final Timer phaseTimer = new Timer();
    private final Timer cycleTimer = new Timer();
    // 暴击冷却计时：每次成功打出重锤攻击后重置。刻意不放进 resetState()，
    // 否则每次「无目标」都会把冷却清掉，冷却就永远生效不了。
    private final Timer critTimer = new Timer();

    // 缓降渐进下坠状态
    private boolean gradualActive = false;
    private double gradualStartX;
    private double gradualStartY;
    private double gradualStartZ;
    // 已累计下坠深度（格）：用内部计数而非实时 getY，避免被服务端回弹覆盖进度
    private double gradualFallen = 0.0;

    public VoidMace() {
        super("VoidMace", Module.Category.Combat);
        this.setChinese("虚空重锤");
        INSTANCE = this;
    }

    public static boolean shouldDisableNoFall() {
        return INSTANCE != null && INSTANCE.isOn();
    }

    @Override
    public void onEnable() {
        if (!nullCheck()) {
            this.resetState();
        }
    }

    @Override
    public void onDisable() {
        if (this.timerActive) {
            tcp.TIMER.reset();
            this.timerActive = false;
        }

        this.resetState();
    }

    private void resetState() {
        this.voidPhase = VoidMace.VoidPhase.IDLE;
        this.phaseTimer.reset();
        this.cycleTimer.reset();
        this.originalX = 0.0;
        this.originalY = 0.0;
        this.originalZ = 0.0;
        this.gradualActive = false;
        this.gradualFallen = 0.0;
    }

    @EventListener(priority = 250)
    public void onPacketReceive(PacketEvent.Receive event) {
        if (nullCheck() || !this.isOn()) {
            return;
        }
        // 线程安全关键：PacketEvent 的回调在 Netty 网络线程上执行。
        // 直接在 Netty 线程上改 mc.player 位置/状态会并发出实体的区块索引重建，
        // 曾被实测抛 NPE（LongAVLTreeSet.add 的 p==null）导致客户端崩溃掉线。
        // 因此所有对 mc.player / 状态位的修改一律切回主线程（client tick）执行。
        if (event.getPacket() instanceof PlayerPositionLookS2CPacket packet) {
            mc.execute(() -> {
                if (mc.player == null) {
                    return;
                }
                mc.player.setPosition(packet.getX(), packet.getY(), packet.getZ());
                mc.player.setYaw(packet.getYaw());
                mc.player.setPitch(packet.getPitch());
                mc.player.fallDistance = 0.0F;
                // 缓降渐进下坠中收到的校正包只是服务端把坐标拉回：重对齐下坠起点、保留下坠进度，
                // 避免 resetState 把 gradualActive/gradualFallen 清空，导致永远到不了攻击深度而打不出伤害
                if (this.gradualActive && this.slowFallFix.getValue() && mc.player.hasStatusEffect(StatusEffects.SLOW_FALLING)) {
                    this.gradualStartX = packet.getX();
                    this.gradualStartY = packet.getY();
                    this.gradualStartZ = packet.getZ();
                } else {
                    this.resetState();
                }
                if (this.debugLog.getValue()) {
                    System.out.println("[VoidMace] 收到位置校正包 -> 已回弹至 " + packet.getX() + ", " + packet.getY() + ", " + packet.getZ());
                }
            });
        }
    }

    @EventListener
    public void onPacketSend(PacketEvent.Send event) {
        // [光环联动] Aura 的普通攻击（以及手动点击）只要当时手持重锤，就会消耗服端的重锤暴击冷却。
        // 这里把这些攻击一并计入冷却，避免本模块在冷却未过时白走一轮虚空流程。
        // 注意：鬼手模式下 Aura 攻击时手持的是原物品，天然不计入，正是我们想要的。
        if (!this.auraSync.getValue() || mc.player == null) {
            return;
        }
        if (event.getPacket() instanceof PlayerInteractEntityC2SPacket packet
                && Criticals.getInteractType(packet) == PlayerInteractEntityC2SPacket.InteractType.ATTACK
                && mc.player.getMainHandStack().getItem() == Items.MACE) {
            this.critTimer.reset();
        }
    }

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (nullCheck() || !event.isPre()) {
            return;
        }
        // 鬼手：主手非重锤、但快捷栏里有重锤时同样视为可用。
        // 真正的切换只发生在 tryAttack 里（攻击那一瞬间），这样 Aura 在本 tick 的普通攻击
        // 看到的仍是原物品，不会也被算成重锤攻击、白白吃掉服端暴击冷却。
        if (this.requireMace.getValue() && !this.hasMaceAccess()) {
            this.idle();
            return;
        }
        if (this.getTarget() == null) {
            // 无有效目标：恢复 Timer 并重置流程
            this.idle();
            this.resetState();
            return;
        }
        // 暴击冷却：冷却未到就完全不动 —— 不瞬移、不发任何位移包
        if (!this.critReady()) {
            this.idle();
            return;
        }
        if (this.slowFallFix.getValue() && mc.player.hasStatusEffect(StatusEffects.SLOW_FALLING)) {
            // 缓降处理：开启且处于缓降时改用渐进下坠，避免大跳变瞬移被服务端回滚卡虚空
            this.handleGradualFall();
        } else if (this.mode.is(VoidMace.Mode.DoublePacket)) {
            this.handleDoublePacket();
        } else {
            this.handleLegacyFlow();
        }
    }

    // 恢复 Timer 并待机（缓降渐进下坠也需先通过各项前置检查，避免拿剑仍触发）
    private void idle() {
        if (this.timerActive) {
            tcp.TIMER.reset();
            this.timerActive = false;
        }
    }

    /**
     * 是否具备打出重锤攻击的条件。
     * 手持重锤恒为真；鬼手开启时，快捷栏里有重锤也算（攻击瞬间会临时切过去）。
     */
    private boolean hasMaceAccess() {
        if (mc.player.getMainHandStack().getItem() == Items.MACE) {
            return true;
        }
        return this.ghostHand.getValue() && InventoryUtil.findItem(Items.MACE) != -1;
    }

    /** 服端重锤暴击冷却是否已过；冷却时长设为 0 即视为永远就绪 */
    private boolean critReady() {
        double cd = this.critCooldown.getValue();
        return cd <= 0.0 || this.critTimer.passedS(cd);
    }

    // —— 鬼手：临时切到重锤再切回 ——
    // 关键点：切与切回必须在同一 tick 内完成。InventoryUtil.switchToSlot 会同时改本地
    // selectedSlot 并发出 UpdateSelectedSlotC2SPacket，因此服务端在收到攻击包时认为你手持重锤，
    // 而本地渲染发生在 tick 之后，玩家全程看到的仍是原物品（切手对本地与对手都不可见）。

    /** 若需要则切到快捷栏里的重锤，返回需要恢复的槽位；未发生切换返回 -1 */
    private int ghostHandBegin() {
        if (!this.ghostHand.getValue() || mc.player.getMainHandStack().getItem() == Items.MACE) {
            return -1;
        }
        int maceSlot = InventoryUtil.findItem(Items.MACE);
        if (maceSlot == -1) {
            return -1;
        }
        int previousSlot = mc.player.getInventory().selectedSlot;
        InventoryUtil.switchToSlot(maceSlot);
        return previousSlot;
    }

    /** 恢复鬼手切换前的槽位；restoreSlot 为 -1 表示本轮没切过 */
    private void ghostHandEnd(int restoreSlot) {
        if (restoreSlot != -1) {
            InventoryUtil.switchToSlot(restoreSlot);
        }
    }

    // 缓降渐进下坠：缓降允许下坠约 0.5 格/tick，逐格合法下坠累计 fallDistance，到深度后回位攻击
    // 注：深度用内部计数（gradualFallen）推进，不依赖实时 getY，避免被服务端回弹覆盖进度导致永远下不到目标
    private void handleGradualFall() {
        if (this.getTarget() == null) {
            this.gradualActive = false;
            return;
        }

        // 开始新一轮渐进下坠
        if (!this.gradualActive) {
            if (!this.cycleTimer.passedMs((long) this.cycleDelay.getValue())) {
                return;
            }

            this.cycleTimer.reset();
            this.gradualStartX = mc.player.getX();
            this.gradualStartY = mc.player.getY();
            this.gradualStartZ = mc.player.getZ();
            this.gradualFallen = 0.0;
            this.gradualActive = true;
            return;
        }

        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();
        double fallTarget = this.gradualFall.getValue();

        if (this.gradualFallen < fallTarget) {
            // 每 tick 下坠 0.5 格（缓降合法速度，服务端不拒、不触发回滚），用计数推进累计深度
            double nextY = Math.max(y - 0.5, this.gradualStartY - fallTarget);
            mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, nextY, z, false));
            if (!this.viewLock.getValue()) {
                mc.player.setPosition(x, nextY, z);
            }
            this.gradualFallen += 0.5;
        } else {
            // 到达目标深度 → 回位 + 攻击 + 结束本轮
            double liftY = this.gradualStartY + this.returnLift.getValue();
            mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, liftY, z, false));
            if (!this.viewLock.getValue()) {
                mc.player.setPosition(x, liftY, z);
            }
            // 摔落距离用真实下坠深度（GradualFall）而非 FallHeight，二者才能匹配服务端位置差判定
            mc.player.fallDistance = (float) fallTarget;
            this.tryAttack();
            this.gradualFallen = 0.0;
            this.gradualActive = false;
            if (this.debugLog.getValue()) {
                System.out.println("[VoidMace] 渐进锤: 深度=" + String.format("%.0f", this.gradualFall.getValue())
                        + " 格 | 目标=" + this.getTarget().getName().getString());
            }
        }
    }

    // —— DoublePacket：同 tick 背靠背双包 ——
    private void handleDoublePacket() {
        if (!this.cycleTimer.passedMs((long)this.cycleDelay.getValue())) {
            return;
        }

        // 触发距离前置检查：目标不可达（超 AttackRange）不启动虚空穿梭，避免打不到还空耗发包
        if (!this.canReachTarget()) {
            return;
        }

        this.cycleTimer.reset();
        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();
        // 记录本轮起始是否为 burrow 状态，供出洞/回洞使用（y 随后会被抬升修改，先保留原位）
        double origY = y;
        boolean wasBurrowed = this.burrowBypass.getValue() && this.isPlayerBurrowed();

        // BurrowBypass：若玩家卡进实心方块（burrow），先发「出洞包」抬升出方块，再走虚空穿梭，
        // 避免服务端碰撞/推出方块打断摔落距离累计（与 AntiWeb 同构）
        if (wasBurrowed) {
            mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, y + this.burrowLift.getValue(), z, false));
            if (!this.viewLock.getValue()) {
                mc.player.setPosition(x, y + this.burrowLift.getValue(), z);
            }
            y += this.burrowLift.getValue();
        }

        // AntiWeb：若玩家被蜘蛛网粘住，先发「出网包」抬升，使服务端脱离网内减速状态
        if (this.antiWeb.getValue() && this.isPlayerInWeb()) {
            double lift = this.antiWebLift.getValue();
            mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, y + lift, z, false));
            if (!this.viewLock.getValue()) {
                mc.player.setPosition(x, y + lift, z);
            }
            y += lift;
        }

        // 同一 tick 内连续发出「去虚空包」与「回原位包」，服务端按序在同 tick 处理，
        // 伤害检测执行时玩家位置已回原位，避免虚空滞留扣血
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, this.voidY.getValue(), z, false));
        mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, y + this.returnLift.getValue(), z, false));
        if (!this.viewLock.getValue()) {
                mc.player.setPosition(x, y + this.returnLift.getValue(), z);
                // 摔落距离取实际下潜落差（该深度决定服务端 Mace 加成），仅本地视觉用
                mc.player.fallDistance = (float)(y - this.voidY.getValue());
            } else {
                // 视角锁定时保持镜头稳定、不播摔落震动
                mc.player.fallDistance = 0.0F;
            }
            this.tryAttack();

        // AutoReburrow：打完补发「回洞包」把位置设回 burrow 原位，尝试回到洞内
        // （服务端是否接受「位移进实心方块」取决于服端行为：不顶出 → 仅出洞瞬间暴露；顶出 → 退回顶面，可关闭）
        if (this.autoReburrow.getValue() && wasBurrowed) {
            mc.getNetworkHandler().sendPacket(new PositionAndOnGround(x, origY, z, false));
            if (!this.viewLock.getValue()) {
                mc.player.setPosition(x, origY, z);
            }
        }

        if (this.debugLog.getValue()) {
            double drop = y - this.voidY.getValue();
            System.out.println("[VoidMace] 双包完成: y=" + String.format("%.1f", y) + " -> void=" + String.format("%.1f", this.voidY.getValue())
                    + " -> back=" + String.format("%.1f", y + this.returnLift.getValue())
                    + " | 实际落差=" + String.format("%.1f", drop)
                    + " | wasBurrow=" + wasBurrowed + " | inWeb=" + (this.antiWeb.getValue() && this.isPlayerInWeb())
                    + " | 目标=" + (this.getTarget() != null ? this.getTarget().getName().getString() : "null"));
        }
    }

    // 判断玩家是否处于蜘蛛网中（检查脚下/身体占位三格，覆盖两格高蜘蛛网与头顶悬网场景）
    private boolean isPlayerInWeb() {
        BlockPos pos = mc.player.getBlockPos();
        return mc.world.getBlockState(pos).isOf(Blocks.COBWEB)
                || mc.world.getBlockState(pos.up()).isOf(Blocks.COBWEB)
                || mc.world.getBlockState(pos.up().up()).isOf(Blocks.COBWEB);
    }

    // 判断玩家是否卡进实心方块（burrow：脚底方块为完整实心，如黑曜石）
    private boolean isPlayerBurrowed() {
        BlockPos pos = mc.player.getBlockPos();
        return mc.world.getBlockState(pos).isFullCube(mc.world, pos);
    }

    // —— Legacy：原等待型（虚空滞留 + Timer 加速）——
    private void handleLegacyFlow() {
        switch (this.voidPhase) {
            case IDLE:
                if (!this.cycleTimer.passedMs((long)this.cycleDelay.getValue())) {
                    return;
                }

                // 触发距离前置检查：目标不可达则待机，不启动虚空穿梭
                if (!this.canReachTarget()) {
                    return;
                }

                this.originalX = mc.player.getX();
                this.originalY = mc.player.getY();
                this.originalZ = mc.player.getZ();
                double targetY = this.voidY.getValue();
                mc.getNetworkHandler().sendPacket(new PositionAndOnGround(this.originalX, targetY, this.originalZ, false));
                if (!this.viewLock.getValue()) {
                    mc.player.setPosition(this.originalX, targetY, this.originalZ);
                    mc.player.fallDistance = (float)(this.originalY - targetY);
                } else {
                    mc.player.fallDistance = 0.0F;
                }
                tcp.TIMER.set(this.timerSpeed.getValueFloat());
                this.timerActive = true;
                this.voidPhase = VoidMace.VoidPhase.FALLING;
                this.phaseTimer.reset();
                break;
            case FALLING:
                if (!this.phaseTimer.passedMs((long)this.fallTime.getValue())) {
                    return;
                }

                double returnY = this.originalY + 1.0;
                mc.getNetworkHandler().sendPacket(new PositionAndOnGround(this.originalX, returnY, this.originalZ, false));
                if (!this.viewLock.getValue()) {
                    mc.player.setPosition(this.originalX, returnY, this.originalZ);
                }
                if (this.timerActive) {
                    tcp.TIMER.reset();
                    this.timerActive = false;
                }

                if (this.attackPackets.getValueInt() > 0) {
                    this.tryAttack();
                }

                // [暴击冷却改动] 打完回 IDLE，交由 onTick 的暴击冷却闸门决定下一轮何时开始。
                // 原实现在同一分支里立刻再下虚空并持续循环，那样暴击冷却形同虚设，
                // 而且每个循环都在白发一轮无意义的位移包。回 IDLE 也顺带补上了目标可达性检查。
                this.voidPhase = VoidMace.VoidPhase.IDLE;
                this.cycleTimer.reset();
                break;
        }
    }

    // 触发距离前置检查：目标存在且中心距离在 AttackRange 内才允许启动虚空穿梭
    // 用实体中心距离（比 tryAttack 的盒体距离略保守），宁可少打也不空耗发包
    private boolean canReachTarget() {
        Entity target = this.getTarget();
        if (target != null && mc.player.distanceTo(target) <= this.attackRange.getValue()) {
            return true;
        }
        // 触发距离前置检查失败：目标不可达，不启动虚空穿梭
        if (this.debugLog.getValue()) {
            double d = target != null ? mc.player.distanceTo(target) : -1.0;
            System.out.println("[VoidMace] 目标不可达-跳过触发: range=" + String.format("%.1f", this.attackRange.getValue())
                    + " | dist=" + String.format("%.2f", d) + " | target=" + (target != null ? target.getName().getString() : "null"));
        }
        return false;
    }

    private void tryAttack() {
        Entity targetEntity = this.getTarget();
        if (targetEntity != null) {
            Vec3d targetPos = MathUtil.getClosestPointToBox(mc.player.getEyePos(), targetEntity.getBoundingBox());
            double distance = mc.player.getEyePos().distanceTo(targetPos);
            boolean canSee = mc.player.canSee(targetEntity);
            if (canSee) {
                if (distance > this.attackRange.getValue()) {
                    if (this.debugLog.getValue()) {
                        System.out.println("[VoidMace] 可视线超出攻击范围-放弃攻击: range=" + String.format("%.1f", this.attackRange.getValue())
                                + " | dist=" + String.format("%.2f", distance) + " | target=" + targetEntity.getName().getString());
                    }
                    return;
                }
            } else if (distance > this.wallRange.getValue()) {
                if (this.debugLog.getValue()) {
                    System.out.println("[VoidMace] 隔墙超出墙距-放弃攻击: wallRange=" + String.format("%.1f", this.wallRange.getValue())
                            + " | dist=" + String.format("%.2f", distance) + " | target=" + targetEntity.getName().getString());
                }
                return;
            }

            // 鬼手：此刻主手不是重锤就临时切到快捷栏里的重锤，打完在 finally 里切回（同 tick 完成）
            int restoreSlot = this.ghostHandBegin();
            try {
                int packetsToSend = this.attackPackets.getValueInt();
                boolean viaAura = this.requireAura.getValue() && Aura.INSTANCE != null && Aura.INSTANCE.isOn() && Aura.target != null;
                if (viaAura) {
                    // 走 Aura 的多段攻击：此时主手已被鬼手切到重锤，Aura 发出的攻击即为重锤攻击
                    Aura.INSTANCE.doMultiAttack(packetsToSend);
                } else {
                    for (int i = 0; i < packetsToSend; i++) {
                        mc.getNetworkHandler().sendPacket(PlayerInteractEntityC2SPacket.attack(targetEntity, mc.player.isSneaking()));
                    }

                    if (this.swing.getValue()) {
                        EntityUtil.swingHand(Hand.MAIN_HAND, SwingSide.All);
                    }
                }
                // 攻击已真正打出：此刻才开始计暴击冷却。
                // 放在发包之后，是为了让上面因超距提前 return 的路径不占用冷却。
                this.critTimer.reset();
                if (this.debugLog.getValue()) {
                    System.out.println("[VoidMace] 攻击: packets=" + packetsToSend + " | viaAura=" + viaAura
                            + " | canSee=" + canSee + " | dist=" + String.format("%.2f", distance)
                            + " | 鬼手=" + (restoreSlot != -1)
                            + " | target=" + targetEntity.getName().getString());
                }
            } finally {
                this.ghostHandEnd(restoreSlot);
            }
        } else if (this.debugLog.getValue()) {
            System.out.println("[VoidMace] 攻击跳过-当前无有效目标");
        }
    }

    private Entity getTarget() {
        if (this.requireAura.getValue()) {
            if (Aura.INSTANCE == null || !Aura.INSTANCE.isOn()) {
                return null;
            }
            Entity auraTarget = Aura.target;
            if (this.isValidTarget(auraTarget)) {
                return auraTarget;
            }
            // [光环联动] Aura 的 WeaponOnly（默认开）在「主手不是武器」时会把 target 置空
            //（Aura.java:158-161，只认剑/斧/重锤/三叉戟），而鬼手的使用场景恰恰就是手上不拿重锤。
            // 这里用 Aura 自己的目标查找兜底 —— 该方法已含敌人过滤、视线与 WallRange 判定，
            // 只是绕开了 WeaponOnly，不改变 Aura 自身行为。
            if (this.ghostHand.getValue()) {
                Entity fallback = Aura.INSTANCE.getTarget(this.attackRange.getValue());
                return this.isValidTarget(fallback) ? fallback : null;
            }
            return null;
        } else {
            PlayerEntity closest = null;
            double minDist = Double.MAX_VALUE;

            for (PlayerEntity player : mc.world.getPlayers()) {
                if (this.isValidTarget(player)) {
                    double dist = mc.player.distanceTo(player);
                    if (dist < minDist) {
                        minDist = dist;
                        closest = player;
                    }
                }
            }

            return closest;
        }
    }

    private boolean isValidTarget(Entity entity) {
        if (entity != null && entity != mc.player && entity.isAlive()) {
            return entity instanceof LivingEntity living && living.isDead() ? false : !(entity instanceof PlayerEntity player && tcp.FRIEND.isFriend(player));
        } else {
            return false;
        }
    }

    @Override
    public String getInfo() {
        return this.mode.getValue().name();
    }

    // 工作模式
    public enum Mode {
        DoublePacket,
        Legacy;

    }

    private enum VoidPhase {
        IDLE,
        FALLING;

    }
}
