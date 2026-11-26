// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/combat/AutoCrystalPlus.java
/*
 * 迁移自 AlienV4 (dev.luminous.mod.modules.impl.combat.AutoCrystalPro)
 * 重命名：dev.luminous -> team.tcp
 * 类名：AutoCrystalPro -> AutoCrystalPlus（TCPHack 已存在原版 AutoCrystal，两者并存）
 * 迁移适配点：
 *   1. Alien -> tcp，Alien.ROTATION -> tcp.ROTATION，Alien.FRIEND -> tcp.FRIEND
 *   2. 渲染捕获标记 -> team.tcp.api.utils.render.CaptureMark
 *   3. HoleKick / HoleKickTest 在 TCPHack 中不存在，降级为 isHoleKickActive() 恒 false
 *   4. [已修] 原先反射读 PacketMine.silentSlot，而该字段在 TCPHack 中不存在 ——
 *      反射恒抛被 catch 吞掉，「静默挖矿时不抢槽」的保护实际从未生效。
 *      现改为调用 PacketMine.isSilentSwitching()（见该方法的注释）
 * 参数默认值 = AutoCrystalPro 官方默认值
 */
package team.tcp.mod.modules.impl.combat;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.EntitySpawnedEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.RotationEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.combat.CrystalTrace;
import team.tcp.api.utils.math.AnimateUtil;
import team.tcp.api.utils.math.DamageUtils;
import team.tcp.api.utils.math.ExplosionUtil;
import team.tcp.api.utils.math.PredictUtil;
import team.tcp.api.utils.math.Timer;
import team.tcp.mod.modules.impl.combat.AutoPush;
import team.tcp.mod.modules.impl.combat.AutoWeb;
import team.tcp.mod.modules.impl.exploit.Phase;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.render.CaptureMark;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.asm.accessors.IUpdateSelectedSlotC2SPacket;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.ClientSetting;
import team.tcp.mod.modules.impl.player.PacketMine;
import team.tcp.mod.modules.settings.enums.SwingSide;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.awt.Color;
import java.text.DecimalFormat;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitiesDestroyS2CPacket;
import net.minecraft.block.Blocks;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.Entity.RemovalReason;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;

public class AutoCrystalPlus extends Module {
    public static AutoCrystalPlus INSTANCE;
    private static final float DAMAGE_TIE_THRESHOLD = 1.0F;
    private static final float TARGET_DAMAGE_WEIGHT = 10.0F;
    private static final float SELF_DAMAGE_WEIGHT = 0.4F;
    private static final float LETHAL_BONUS = 500.0F;
    private static final float FACE_PLACE_BONUS = 40.0F;
    private static final float VISIBILITY_BONUS = 5.0F;
    private final EnumSetting<AutoCrystalPlus.Page> page = this.add(new EnumSetting<>("Page", AutoCrystalPlus.Page.Targeting));
    private final SliderSetting targetRange = this.add(
        new SliderSetting("TargetRange", 16.0, 0.0, 20.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Targeting).setSuffix("m")
    );
    private final SliderSetting crystalRange = this.add(
        new SliderSetting("CrystalRange", 8.0, 0.0, 12.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Targeting).setSuffix("m")
    );
    private final BooleanSetting antiFriendKill = this.add(
        new BooleanSetting("AntiFriendKill", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Targeting)
    );
    private final BooleanSetting ignoreNakeds = this.add(new BooleanSetting("IgnoreNakeds", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Targeting));
    private final BooleanSetting rotate = this.add(new BooleanSetting("Rotate", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Rotate).setParent());
    private final BooleanSetting onPlace = this.add(
        new BooleanSetting("RotatePlace", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Rotate && this.rotate.isOpen())
    );
    private final BooleanSetting onBreak = this.add(
        new BooleanSetting("RotateBreak", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Rotate && this.rotate.isOpen())
    );
    private final BooleanSetting yawStep = this.add(
        new BooleanSetting("YawStep", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Rotate && this.rotate.isOpen()).setParent()
    );
    private final SliderSetting steps = this.add(
        new SliderSetting(
            "Steps", 0.3, 0.0, 1.0, 0.01, () -> this.page.getValue() == AutoCrystalPlus.Page.Rotate && this.rotate.isOpen() && this.yawStep.isOpen()
        )
    );
    private final BooleanSetting checkLook = this.add(
        new BooleanSetting("CheckLook", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Rotate && this.rotate.isOpen() && this.yawStep.isOpen())
    );
    private final SliderSetting fov = this.add(
        new SliderSetting(
            "Fov",
            30.0,
            0.0,
            90.0,
            () -> this.page.getValue() == AutoCrystalPlus.Page.Rotate && this.rotate.isOpen() && this.yawStep.isOpen() && this.checkLook.getValue()
        )
    );
    private final SliderSetting priority = this.add(
        new SliderSetting("Priority", 10, 0, 100, () -> this.page.getValue() == AutoCrystalPlus.Page.Rotate && this.rotate.isOpen() && this.yawStep.isOpen())
    );
    private final BooleanSetting place = this.add(new BooleanSetting("Place", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Place).setParent());
    private final SliderSetting placeDelay = this.add(
        // 默认 0 = 不额外等待，与移植前"每 tick 都能放"的节奏一致。
        // 曾经默认 60ms，实战反馈是"攻速明显变慢"，所以默认改成不限速，想要节制再自己调大。
        new SliderSetting("PlaceDelay", 0.0, 0.0, 500.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen()).setSuffix("ms")
    );
    /**
     * <b>伤害自适应延迟</b>（移植自参考实现的 {@code Smart}）。
     *
     * <p>关闭时：放位等 {@code PlaceDelay}、引爆等 {@code BreakDelay}，两个固定值。
     *
     * <p>打开时：<b>放位不再等待</b>；引爆延迟按「这颗水晶会炸到自己多少」缩放 ——
     * {@code 延迟 = MaxDelay × (1 − clamp(自伤 / FullDamage, 0, 1))}。
     * 读法：自伤 0 → 等满 {@code MaxDelay}；自伤 ≥ {@code FullDamage} → 立刻爆。
     * 自己脚下那颗越疼，越急着打掉它。
     */
    private final BooleanSetting smart = this.add(new BooleanSetting("Smart", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Place));
    private final SliderSetting maxDelay = this.add(
        new SliderSetting("MaxDelay", 1000.0, 0.0, 5000.0, 10.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.smart.getValue()).setSuffix("ms")
    );
    private final SliderSetting fullDamage = this.add(
        new SliderSetting("FullDamage", 12.0, 1.0, 36.0, 0.5, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.smart.getValue()).setSuffix("hp")
    );
    /**
     * <b>放位扫描节流</b>（对齐参考实现的 {@code PosUpdateDelay}）。
     *
     * <p>扫描一圈候选点要为每个位置做可见性射线 + 两次爆炸伤害模拟，是水晶最贵的部分；
     * 而实战里站位在几十毫秒内不会变，逐 tick 重算是纯浪费 —— 也是"人多/水晶多就掉帧"的元凶。
     *
     * <p>现在：扫描结果会被缓存，只有满足下面任一条才真的重算 ——
     * 缓存超过本值 / 换了目标 / 目标位置偏离缓存时的预测位置超过 {@code ScanReuseMove}。
     * 复用时仍会做一次廉价有效性校验（还能不能放、有没有被占），不通过就立刻重算。
     */
    private final SliderSetting posUpdateDelay = this.add(
        // 默认 0 = 每次都重扫（等于移植前的行为）。50ms 虽然省算力，但目标一移动，最佳点就会晚 1 tick 才跟上。
        new SliderSetting("PosUpdateDelay", 0.0, 0.0, 500.0, 5.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen()).setSuffix("ms")
    );
    /** 目标相对"上次扫描时用的预测位置"移动超过这么多格就强制重算（默认 0.5） */
    private final SliderSetting scanReuseMove = this.add(
        new SliderSetting("ScanReuseMove", 0.5, 0.0, 3.0, 0.1, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen()).setSuffix("m")
    );
    private final SliderSetting placeRange = this.add(
        new SliderSetting("PlaceRange", 5.0, 0.0, 6.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen()).setSuffix("m")
    );
    private final SliderSetting wallRange = this.add(
        new SliderSetting("PlaceWallRange", 5.0, 0.0, 6.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen()).setSuffix("m")
    );
    private final SliderSetting minDamage = this.add(
        new SliderSetting("PlaceMinDamage", 4.5, 0.0, 36.0, 0.5, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen())
            .setSuffix("hp")
    );
    private final SliderSetting maxSelfDamage = this.add(
        new SliderSetting("PlaceMaxSelfDamage", 12.0, 0.0, 36.0, 0.5, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen())
            .setSuffix("hp")
    );
    private final SliderSetting damageRatio = this.add(
        new SliderSetting("DamageRatio", 1.8, 0.0, 5.0, 0.1, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen()).setSuffix("x")
    );
    /**
     * <b>S1 上界粗筛</b>：扫描候选点前先算「完全不遮挡」的伤害上界，上界都够不到门槛就直接丢。
     *
     * <p>上界见 {@link DamageUtils#explosionDamageUpperBound}：它把 exposure 取 1，
     * 而伤害公式对 impact 单调递增、护甲减免对伤害也单调 ⇒ 上界 ≥ 真实伤害。
     * 因此「上界 &lt; 门槛」的点，精算出来一定也过不了门槛 —— <b>过滤结果与逐个精算完全一致</b>，
     * 不是近似，也不需要实测校准。省掉的正是最贵的那两项：可见性射线 + 两次爆炸模拟。
     */
    private final BooleanSetting s1Prune = this.add(
        new BooleanSetting("S1Prune", true).setChinese("S1上界粗筛")
    );
    /**
     * <b>比例硬否决</b>（对齐参考实现的 {@code Class_1029} 第 70 行）。
     *
     * <p><b>默认关闭 = 与改动前完全一致。</b>
     *
     * <p>关闭时（现状）：「他伤 / 自伤」不达 {@code DamageRatio} 的候选点<b>照样参与</b>，
     * 只是 {@code Balance} 打开时扣 5 分 —— 也就是"没有更好的就放它"。
     *
     * <p>打开时：不达标的候选点<b>连候选都不算</b>，直接丢掉，不给它任何机会。
     * 这是参考实现的原始行为。<b>代价是被压制时可能一颗都不放</b>（宁可空着也不亏本），
     * 收益是不再有"白送一颗亏水晶"的情况。
     *
     * <p>能一击必杀时（{@code canKill}）不适用 —— 与参考实现一致（它先判 KILL 直接放行）。
     */
    private final BooleanSetting strictBalance = this.add(
        new BooleanSetting("StrictBalance", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen())
    );
    /**
     * 遮挡计算是否考虑「正在被挖的方块」与「候选点自己的底座」。
     *
     * <p><b>默认关闭 = 与改动前完全一致。</b>打开后会改变候选点的伤害数值，
     * 因此也<b>会改变决策</b> —— 请用 {@code Trace} 做前后对比再决定留不留（见 docs/水晶开发文档.md R16）。
     *
     * <p>关闭时存在的两处偏差（第 4 轮审计确认）：
     * <ul>
     *   <li>候选点的底座此刻可能还是空气，却按"放完黑曜石之后"的伤害排序 —— 系统性<b>高估</b>；</li>
     *   <li>正在被挖的方块仍按"完整挡伤害"参与遮挡 —— 系统性<b>低估</b>。</li>
     * </ul>
     */
    private final BooleanSetting miningAware = this.add(
        new BooleanSetting("MiningAwareDamage", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen())
    );
    public final BooleanSetting replace = this.add(
        new BooleanSetting("Replace", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen())
    );
    public final BooleanSetting airPlace = this.add(
        new BooleanSetting("AirPlace", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Place && this.place.isOpen())
    );
    private final BooleanSetting breakCrystal = this.add(new BooleanSetting("Break", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Break).setParent());
    /**
     * 敌方水晶反制：把「别人的水晶」也纳入引爆评估。
     *
     * <p>默认<b>关闭</b> —— 这是新增行为，不是修 bug。
     * 打开后每一 tick 会把 {@code BreakRange} 内的水晶（不只是自己放的那颗）都算一遍伤害，
     * 满足同一套闸门的就打掉。见 {@code docs/水晶开发文档.md} 阶段 4c。
     */
    private final BooleanSetting enemyCrystals = this.add(
        new BooleanSetting("EnemyCrystals", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
    );
    private final SliderSetting breakDelay = this.add(
        // 同 PlaceDelay：默认 0 恢复移植前的引爆节奏
        new SliderSetting("BreakDelay", 0.0, 0.0, 500.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
            .setSuffix("ms")
    );
    private final SliderSetting breakRange = this.add(
        new SliderSetting("BreakRange", 5.0, 0.0, 6.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen()).setSuffix("m")
    );
    private final SliderSetting breakWallRange = this.add(
        new SliderSetting("BreakWallRange", 5.0, 0.0, 6.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
            .setSuffix("m")
    );
    private final SliderSetting breakMinDamage = this.add(
        new SliderSetting("BreakMinDamage", 3.0, 0.0, 36.0, 0.5, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
            .setSuffix("hp")
    );
    private final SliderSetting breakMaxSelfDamage = this.add(
        new SliderSetting("BreakMaxSelfDamage", 12.0, 0.0, 36.0, 0.5, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
            .setSuffix("hp")
    );
    private final BooleanSetting antiSuicide = this.add(
        new BooleanSetting("AntiSuicide", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
    );
    private final BooleanSetting onlyHold = this.add(
        new BooleanSetting("OnlyHold", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
    );
    private final BooleanSetting balance = this.add(
        new BooleanSetting("Balance", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
    );
    private final BooleanSetting inhibit = this.add(
        new BooleanSetting("Inhibit", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
    );
    private final EnumSetting<AutoCrystalPlus.Instant> instant = this.add(
        new EnumSetting<>("Instant", AutoCrystalPlus.Instant.Always, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
    );
    /**
     * 引爆之后立刻补一张网（移植旧版 AutoCrystal 的 WebReset 连招，默认开）。
     *
     * <p>语义就是"炸一下再糊一脸网"：把刚被炸的人钉在原地，好接着下一颗。
     * 走 {@code AutoWeb.forceWebOn} 静态入口，<b>不要求 AutoWeb 模块开着</b> ——
     * 平时不想让它乱放网就把 AutoWeb 关掉，这一下照样吃得到。
     */
    private final BooleanSetting postWeb = this.add(
        new BooleanSetting("PostWeb", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen())
    );
    /** 两张网之间的最小间隔：网是消耗品，连爆两颗水晶不该一次糊两张 */
    private final SliderSetting postWebDelay = this.add(
        new SliderSetting("PostWebDelay", 250.0, 0.0, 1000.0, () -> this.page.getValue() == AutoCrystalPlus.Page.Break && this.breakCrystal.isOpen() && this.postWeb.getValue()).setSuffix("ms")
    );
    private final Timer postWebTimer = new Timer();
    private final BooleanSetting extrapolation = this.add(
        new BooleanSetting("Extrapolation", true, () -> this.page.getValue() == AutoCrystalPlus.Page.FacePlace)
    );
    private final EnumSetting<AutoCrystalPlus.Ticks> ticks = this.add(
        new EnumSetting<>(
            "ExtrapolateTicks", AutoCrystalPlus.Ticks.Auto, () -> this.page.getValue() == AutoCrystalPlus.Page.FacePlace && this.extrapolation.getValue()
        )
    );
    private final BooleanSetting draw = this.add(new BooleanSetting("Draw", false, () -> this.page.getValue() == AutoCrystalPlus.Page.FacePlace));
    private final SliderSetting facePlaceHealth = this.add(
        new SliderSetting("FPHealth", 36.0, 0.0, 36.0, 0.5, () -> this.page.getValue() == AutoCrystalPlus.Page.FacePlace).setSuffix("hp")
    );
    private final SliderSetting armorThreshold = this.add(
        new SliderSetting("ArmorThreshold", 100.0, 0.0, 100.0, 1.0, () -> this.page.getValue() == AutoCrystalPlus.Page.FacePlace).setSuffix("%")
    );
    /**
     * 决策遥测。默认关闭 —— 打开后每 20 tick 往聊天栏汇总一行，
     * 用于改造前后做逐条对比（见 docs/水晶开发文档.md 阶段 1）。
     */
    private final BooleanSetting trace = this.add(
        new BooleanSetting("Trace", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Misc)
    );
    /** 逐次决策明细。会刷屏，只在深挖单个场景时开。 */
    private final BooleanSetting traceDetail = this.add(
        new BooleanSetting("TraceDetail", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Misc && this.trace.getValue())
    );

    private final BooleanSetting basePlace = this.add(new BooleanSetting("BasePlace", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Base));
    private final SliderSetting baseMin = this.add(
        new SliderSetting("BaseMin", 6.0, 0.0, 36.0, 0.1, () -> this.page.getValue() == AutoCrystalPlus.Page.Base).setSuffix("hp")
    );
    private final SliderSetting baseMax = this.add(
        new SliderSetting("BaseMax", 12.0, 0.0, 36.0, 0.1, () -> this.page.getValue() == AutoCrystalPlus.Page.Base).setSuffix("hp")
    );
    private final SliderSetting overrideMax = this.add(
        new SliderSetting("MaxOverride", 8.0, 0.0, 36.0, 0.1, () -> this.page.getValue() == AutoCrystalPlus.Page.Base).setSuffix("hp")
    );
    private final BooleanSetting baseBalance = this.add(new BooleanSetting("BaseBalance", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Base));
    private final BooleanSetting onlyBelow = this.add(new BooleanSetting("OnlyBelow", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Base));
    private final BooleanSetting inventory = this.add(new BooleanSetting("InventorySwap", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Base));
    private final BooleanSetting detectMining = this.add(new BooleanSetting("DetectMining", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Base));
    private final SliderSetting baseDelay = this.add(
        new SliderSetting("BaseDelay", 3000, 0, 10000, () -> this.page.getValue() == AutoCrystalPlus.Page.Base).setSuffix("ms")
    );
    private final BooleanSetting render = this.add(new BooleanSetting("Render", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Render).setParent());
    private final EnumSetting<AutoCrystalPlus.RenderMode> renderMode = this.add(
        new EnumSetting<>("RenderMode", AutoCrystalPlus.RenderMode.Surface, () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen())
    );
    private final ColorSetting fill = this.add(
        new ColorSetting("Fill", new Color(255, 0, 0, 80), () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen())
    );
    private final ColorSetting outline = this.add(
        new ColorSetting("Outline", new Color(255, 0, 255, 255), () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen())
    );
    private final SliderSetting lineWidth = this.add(
        new SliderSetting("LineWidth", 1.5, 0.0, 5.0, 0.1, () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen())
    );
    private final SliderSetting surfaceHeight = this.add(
        new SliderSetting(
            "SurfaceHeight",
            0.02,
            0.01,
            0.2,
            0.01,
            () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen() && this.renderMode.getValue() == AutoCrystalPlus.RenderMode.Surface
        )
    );
    private final BooleanSetting fade = this.add(
        new BooleanSetting("Fade", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen())
    );
    private final SliderSetting fadeSpeed = this.add(
        new SliderSetting(
            "FadeSpeed", 0.15, 0.01, 1.0, 0.01, () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen() && this.fade.getValue()
        )
    );
    private final SliderSetting slideSpeed = this.add(
        new SliderSetting("SlideSpeed", 0.2, 0.01, 1.0, 0.01, () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen())
    );
    private final BooleanSetting targetESP = this.add(
        new BooleanSetting("TargetESP", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen())
    );
    private final ColorSetting targetESPColor = this.add(
        new ColorSetting(
            "TargetESPColor",
            new Color(255, 255, 255, 255),
            () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen() && this.targetESP.getValue()
        )
    );
    private final SliderSetting targetESPFadeSpeed = this.add(
        new SliderSetting(
            "TargetFadeSpeed",
            0.15,
            0.01,
            1.0,
            0.01,
            () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen() && this.targetESP.getValue()
        )
    );
    private final BooleanSetting showDamage = this.add(
        new BooleanSetting("ShowDamage", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen())
    );
    private final ColorSetting textColor = this.add(
        new ColorSetting(
            "TextColor",
            new Color(255, 255, 255, 255),
            () -> this.page.getValue() == AutoCrystalPlus.Page.Render && this.render.isOpen() && this.showDamage.getValue()
        )
    );
    private final BooleanSetting pauseEating = this.add(new BooleanSetting("Eating", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Pause));
    private final SliderSetting pauseHealth = this.add(
        new SliderSetting("PauseHealth", 0.0, 0.0, 36.0, 0.5, () -> this.page.getValue() == AutoCrystalPlus.Page.Pause).setSuffix("hp")
    );
    private final BooleanSetting preferHoleKick = this.add(new BooleanSetting("PreferHoleKick", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Pause));
    /** 穿墙（Phase）进行中暂停水晶：那期间位置与服务端不同步，放出去的水晶位置是错的 */
    private final BooleanSetting pausePhase = this.add(new BooleanSetting("PhasePause", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Pause));
    /** 活塞推人（AutoPush）进行中暂停水晶：推人正在抢换手与准星 */
    private final BooleanSetting pausePush = this.add(new BooleanSetting("PushPause", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Pause));
    /** 手持战斗物品按住右键时暂停（金苹果 / 药水 / 弓 / 珍珠…），避免"边吃边放"被服务端拒 */
    private final BooleanSetting pauseCombatUse = this.add(new BooleanSetting("UseItemPause", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Pause));
    /** 预测速度夹取（每 tick 位移上限），防止目标一跳就把水晶扔到天边 */
    private final SliderSetting maxMotionXZ = this.add(
        // 0.6 太紧：目标一冲刺/起跳，预判点就落后半格以上 → 漏放。1.2 覆盖正常跑跳，仍能挡住被击飞那种夸张位移。
        new SliderSetting("MaxMotionXZ", 1.2, 0.0, 2.0, 0.05, () -> this.page.getValue() == AutoCrystalPlus.Page.Predict).setSuffix("/tick")
    );
    private final SliderSetting maxMotionY = this.add(
        // 同上：0.34 起跳/下落跟不上，0.5 更贴合原版重力下的垂直位移
        new SliderSetting("MaxMotionY", 0.5, 0.0, 2.0, 0.02, () -> this.page.getValue() == AutoCrystalPlus.Page.Predict).setSuffix("/tick")
    );
    private final EnumSetting<AutoCrystalPlus.PredictMode> predictMode = this.add(
        new EnumSetting<>("PredictMode", AutoCrystalPlus.PredictMode.None, () -> this.page.getValue() == AutoCrystalPlus.Page.Predict)
    );
    private final EnumSetting<AutoCrystalPlus.TickMode> tickMode = this.add(
        new EnumSetting<>(
            "TickMode",
            AutoCrystalPlus.TickMode.Auto,
            () -> this.page.getValue() == AutoCrystalPlus.Page.Predict && this.predictMode.getValue() != AutoCrystalPlus.PredictMode.None
        )
    );
    private final SliderSetting predictTicks = this.add(
        new SliderSetting(
            "PredictTicks",
            3,
            1,
            20,
            () -> this.page.getValue() == AutoCrystalPlus.Page.Predict
                && this.predictMode.getValue() != AutoCrystalPlus.PredictMode.None
                && this.tickMode.getValue() == AutoCrystalPlus.TickMode.Manual
        )
    );
    private final SliderSetting selfPredictTicks = this.add(
        new SliderSetting(
            "SelfPredictTicks",
            0,
            0,
            10,
            () -> this.page.getValue() == AutoCrystalPlus.Page.Predict
                && this.predictMode.getValue() != AutoCrystalPlus.PredictMode.None
                && this.tickMode.getValue() == AutoCrystalPlus.TickMode.Manual
        )
    );
    private final EnumSetting<AutoCrystalPlus.AutoSwap> autoSwap = this.add(
        new EnumSetting<>("AutoSwap", AutoCrystalPlus.AutoSwap.Silent, () -> this.page.getValue() == AutoCrystalPlus.Page.Misc)
    );
    private final BooleanSetting swapBack = this.add(new BooleanSetting("SwapBack", false, () -> this.page.getValue() == AutoCrystalPlus.Page.Misc));
    /**
     * 静默锁存总开关（原 SilentCrystal）。
     *
     * <p><b>为什么默认开</b>：真正的加速点不在"换槽"，而在<b>不换回来</b> ——
     * 服务端持有槽一旦锁在水晶槽，后续每一颗水晶只要 1 个交互包（0 个换槽包）。
     * 关掉它就退回「换出→放→换回」三包老写法，交互包与换槽包的到达时序没有保证，
     * 手感就是「鬼手比主手慢半拍、时灵时不灵」。
     *
     * <p><b>为什么不会卡住别的模块</b>：空闲 {@link #SILENT_LATCH_IDLE_MS} 毫秒后自动还槽；
     * 任何别的模块真的切槽（被 {@link #onPacketSend} 看到）都会立刻作废锁存。
     */
    private final BooleanSetting silentCrystal = this.add(new BooleanSetting("SilentCrystal", true, () -> this.page.getValue() == AutoCrystalPlus.Page.Misc));
    /**
     * 自杀保护的血量余量：自伤达到「血量 + 吸收 − 本值」就拒绝这一发。
     *
     * <p><b>为什么要有余量</b>：伤害是算出来的，不是查表 —— 位置靠预测（{@code Extrapolation} 猜几 tick 后的站位），
     * 暴露度靠 3D 采样射线，双方一移动就可能差 1~3 点。
     * 算出来 19、实际 20 的那一次，如果红线正好画在满血，人就没了。
     *
     * <p><b>取值</b>：
     * <ul>
     *   <li>{@code 0} = <b>完全对齐参考实现</b>（{@code 自伤 >= 满血} 才否决）—— 最凶，也最赌；</li>
     *   <li>{@code 2} = 默认，留 2 点血余量；</li>
     *   <li>更大 = 更保守（血少时干脆不打）。</li>
     * </ul>
     *
     * <p>放置端（候选点否决）与引爆端（{@link #passesBreakVeto}）<b>共用这一个值</b>，
     * 免得一边松一边紧、出现"放得下却不引爆"那类不一致。
     */
    private final SliderSetting selfReserve = this.add(
        new SliderSetting("SelfReserve", 2.0, 0.0, 6.0, 0.5, () -> this.page.getValue() == AutoCrystalPlus.Page.Misc).setSuffix("hp")
    );
    private final EnumSetting<AutoCrystalPlus.SwingMode> swingMode = this.add(
        new EnumSetting<>("Swing", AutoCrystalPlus.SwingMode.All, () -> this.page.getValue() == AutoCrystalPlus.Page.Misc)
    );
    /** 放位扫描缓存：上次扫描得到的最优解 + 当时的目标/自身预测位置 + 时间戳 */
    private AutoCrystalPlus.PlaceResult cachedPlaceResult;
    private Vec3d cachedScanTargetPos;
    private Vec3d cachedScanSelfPos;
    private int cachedScanTargetId = -1;
    private long cachedScanAt;
    private final CrystalLifecycle lifecycle = new CrystalLifecycle();
    private final Map<Integer, Prediction> predictions = new HashMap<>();
    private long predictionTick = Long.MIN_VALUE;
    private long predictionRevision;
    private volatile long blockRevision;
    private long cachedFingerprint;
    private boolean scanCached;
    private final Map<Integer, Long> emptyTargets = new HashMap<>();
    private Object activeWorld;
    private Packet<?> attackInFlight;
    private int attackEntityId;
    private boolean attackConfirmed;
    private BlockPos placeInFlight;
    private record Prediction(Vec3d actual, Vec3d velocity, int ticks, double maxXZ, double maxY, Vec3d predicted) { }
    private void resetDecisionState() {
        lifecycle.clear(); predictions.clear(); emptyTargets.clear(); scanCached = false;
        cachedPlaceResult = null; predictionTick = Long.MIN_VALUE; thresholdTick = Long.MIN_VALUE; syncPos = null;
    }
    private final Timer placeTimer = new Timer();
    public final Timer breakTimer = new Timer();
    public final Timer lastBreakTimer = this.breakTimer;
    private final Timer noPosTimer = new Timer();
    private final Timer basePlaceTimer = new Timer();
    private final DecimalFormat df = new DecimalFormat("0.0");
    private volatile BlockPos renderPos;
    private volatile BlockPos syncPos;
    public volatile BlockPos crystalPos;
    private volatile BlockPos basePlacePos;
    /** 当前 basePlacePos 是什么时候设上的 —— 垫方块看门狗用（防止某条 defer 分支把它永久挂住） */
    private volatile long basePlaceSince = 0L;
    private volatile PlayerEntity target;
    public volatile float lastDamage = 0.0F;
    private volatile Vec3d directionVec = null;
    private Vec3d curRenderVec = null;
    private Vec3d targetRenderVec = null;
    private double currentFade = 0.0;
    private PlayerEntity targetESPCurrentTarget = null;
    private PlayerEntity targetESPPreviousTarget = null;
    private double targetESPCurrentFade = 0.0;
    private double targetESPPreviousFade = 0.0;
    private int silentCrystalSlot = -1;
    private boolean isSilentCrystalActive = false;
    /**
     * 静默锁存的空闲回收时间。
     *
     * <p>锁存期间服务端认为我们手持水晶槽，而客户端以为自己还拿着别的东西 —— 两边暂时错位。
     * 连发放置时这种错位正是我们要的（省掉两个包），但一旦停手就必须还回去，
     * 否则 Burrow / AutoRegear 这些要放方块的模块会「放不出去」。
     */
    private static final long SILENT_LATCH_IDLE_MS = 1500L;
    private final Timer silentLatchIdle = new Timer();
    /** 正在发本次水晶的交互包 —— 这一包的结算必须按锁存走，不能先还槽。 */
    private boolean crystalPlaceInFlight;
    /** 正在补发还槽包，防止 onPacketSend 被自己触发的包递归处理。 */
    private boolean restoringServerSlot;

    public AutoCrystalPlus() {
        super("AutoCrystalPlus", Module.Category.Combat);
        this.setChinese("自动水晶Plus");
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        resetDecisionState();
        synchronized (this) {
            this.renderPos = null;
            this.syncPos = null;
            this.crystalPos = null;
            this.target = null;
            this.lastDamage = 0.0F;
            this.curRenderVec = null;
            this.targetRenderVec = null;
            this.currentFade = 0.0;
            this.targetESPCurrentTarget = null;
            this.targetESPPreviousTarget = null;
            this.targetESPCurrentFade = 0.0;
            this.targetESPPreviousFade = 0.0;
            this.directionVec = null;
            this.basePlacePos = null;
            this.silentCrystalSlot = -1;
            this.isSilentCrystalActive = false;
        }

        this.noPosTimer.reset();
        // 遥测输出走聊天栏；关模块时解绑，避免关掉之后还在打日志
        CrystalTrace.bind(this::sendMessage);
    }

    @Override
    public void onDisable() {
        resetDecisionState();
        CrystalTrace.setEnabled(false, false);
        CrystalTrace.bind(null);
        synchronized (this) {
            this.renderPos = null;
            this.syncPos = null;
            this.crystalPos = null;
            this.target = null;
            this.lastDamage = 0.0F;
            this.curRenderVec = null;
            this.targetRenderVec = null;
            this.currentFade = 0.0;
            this.targetESPCurrentTarget = null;
            this.targetESPPreviousTarget = null;
            this.targetESPCurrentFade = 0.0;
            this.targetESPPreviousFade = 0.0;
            this.directionVec = null;
            this.basePlacePos = null;
        }

        this.disableSilentCrystal();
    }

    // [D2 清理] 原有一个空的 onThread()，被 ThreadManager 每 0.2ms 调一次。
    // 它不代表"这里有后台选点"—— 选点全程在主线程。空钩子只会误导后来人，
    // 且我们已明确不采纳参考实现的异步世界访问（见 docs/水晶开发文档.md 1.3 / R4），
    // 因此连调用点一起移除。将来真要做后台选点，再按"主线程快照 + 纯计算"的方式重新设计。

    @EventListener
    public void onUpdate(UpdateEvent event) {
        CrystalTrace.setEnabled(this.trace.getValue(), this.traceDetail.getValue());
        CrystalTrace.begin();
        try {
            this.runTick();
        } finally {
            // 放 finally 里：任何分支提前 return 都不能把这次耗时漏掉，
            // 否则统计出的均值会系统性偏低，恰好掩盖「偶发卡顿」这种最想看的情况。
            CrystalTrace.end();
        }
    }

    private void runTick() {
        if (activeWorld != mc.world) { resetDecisionState(); activeWorld = mc.world; }
        lifecycle.expire(System.currentTimeMillis());
        if (!nullCheck()) {
            if (mc.world != null && mc.player != null) {
                if (this.render.getValue() && this.targetESP.getValue()) {
                    CaptureMark.tick();
                }

                if (this.shouldPause()) {
                    CrystalTrace.skip("暂停");
                    this.disableSilentCrystal();
                } else {
                    PlayerEntity newTarget = this.findTarget();
                    if (newTarget != null && newTarget.isAlive()) {
                        this.target = newTarget;
                        tickObsidianPile = hasObsidianPile();
                        thresholdTick = mc.world.getTime();
                        this.refreshThresholds();
                        this.breakEnemyCrystals();
                        this.updateCrystalPos();
                        if (this.silentLatchEnabled()) {
                            this.handleSilentCrystal();
                            // 闲置回收：没有新的放置来续期，就把服务端槽位还给客户端真实槽。
                            // 这条和 onPacketSend 的作废逻辑是双保险 —— 一条管"停手"，一条管"被别人抢"。
                            if (this.isSilentCrystalActive && this.silentLatchIdle.passedMs(SILENT_LATCH_IDLE_MS)) {
                                this.disableSilentCrystal();
                            }
                        } else {
                            // SwapBack / Normal 模式下锁存语义不成立，必须随时把槽位还干净。
                            this.disableSilentCrystal();
                        }

                        BlockPos currentCrystalPos = this.crystalPos;
                        if (currentCrystalPos != null) {
                            this.doCrystal(currentCrystalPos);
                        } else {
                            CrystalTrace.skip("无放置点");
                        }

                    } else {
                        CrystalTrace.skip("无目标");
                        synchronized (this) {
                            this.renderPos = null;
                            this.crystalPos = null;
                            this.basePlacePos = null;
                            this.directionVec = null;
                            this.target = null;
                        }

                        this.disableSilentCrystal();
                    }
                }
            }
        }
    }

    private void updateCrystalPos() {
        PlayerEntity currentTarget = target;
        if (currentTarget == null || !currentTarget.isAlive() || !place.getValue() || !hasCrystalForPlace()) {
            crystalPos = null; basePlacePos = null; lastDamage = 0; return;
        }
        PlaceResult best = findBestPlacePos(currentTarget);
        PlaceResult previous = crystalPos == null || (best != null && crystalPos.equals(best.pos)) ? null : evaluateSelected(crystalPos, currentTarget, basePlacePos != null);
        // 旧点即时重估，同一 score 迟滞而非历史伤害。
        if (previous != null && best != null && !previous.pos.equals(best.pos) && best.score <= previous.score + 3) best = previous;
        crystalPos = best == null ? null : best.pos;
        lastDamage = best == null ? 0 : best.damage;
        renderPos = crystalPos;
        BlockPos nextBase = best != null && best.needBasePlace ? best.pos.down() : null;
        if (!Objects.equals(basePlacePos, nextBase)) basePlaceSince = nextBase == null ? 0 : System.currentTimeMillis();
        basePlacePos = nextBase;
    }

    private void doCrystal(BlockPos pos) {
        if (target == null || (basePlacePos != null && evaluateSelected(pos, target, true) == null)) return;
        if (pos != null && mc.player != null && mc.world != null) {
            if (!this.pauseEating.getValue() || !mc.player.isUsingItem()) {
                BlockPos currentBasePlacePos = this.basePlacePos;
                if (currentBasePlacePos != null && this.basePlace.getValue()) {
                    if (this.basePlaceSince != 0L && System.currentTimeMillis() - this.basePlaceSince > 1500L) {
                        // [卡死修复·看门狗] 垫方块标记挂太久（例如 isBeingMined 一直是真）也强制放行
                        CrystalTrace.skip("垫方块超时");
                        this.basePlacePos = null;
                        this.basePlaceSince = 0L;
                    }
                    if (!this.isValidBase(currentBasePlacePos)) {
                        if (this.doBasePlace(currentBasePlacePos)) {
                            return;
                        }
                        // [卡死修复] doBasePlace 返回 false = 这颗垫方块现在做不了
                        // （自伤过高 / 平衡不过 / 没黑曜石 / 找不到可放置面）。
                        // 旧实现这里不处理就往下走，而下面的常规通路被 basePlacePos 非空挡着
                        // ⇒ 放也不放、爆也不爆，整个模块停摆；只有重开功能或目标丢失才清标记。
                        // 这与用户报的「放一会突然卡住、水晶也炸不了」完全吻合。
                        CrystalTrace.skip("垫方块放弃");
                        this.basePlacePos = null;
                        this.basePlaceSince = 0L;
                    } else {
                        this.basePlacePos = null;
                        this.basePlaceSince = 0L;
                    }
                }

                if (this.basePlacePos == null) {
                    if (this.canPlaceCrystal(pos, false, true)) {
                        if (mc.player.getMainHandStack().getItem().equals(Items.END_CRYSTAL)
                            || mc.player.getOffHandStack().getItem().equals(Items.END_CRYSTAL)
                            || this.findCrystalSlot()) {
                            this.doPlace(pos);
                        }
                    } else {
                        this.doBreak(pos);
                    }
                }
            }
        }
    }

    private boolean doBasePlace(BlockPos pos) {
        if (pos == null || mc.world == null || mc.player == null) {
            return false;
        }

        if (this.isValidBase(pos)) {
            synchronized (this) {
                this.basePlacePos = null;
                return false;
            }
        } else {
            PlayerEntity currentTarget = this.target;
            if (currentTarget != null && !(this.lastDamage < this.baseMin.getValueFloat())) {
                Vec3d explosionPos = new Vec3d(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
                float selfDamage = this.calculatePredictedDamage(explosionPos, mc.player, this.getPredictedSelfPos());
                if (selfDamage > this.baseMax.getValueFloat() && this.lastDamage < this.overrideMax.getValueFloat()) {
                    return false;
                }

                if (this.baseBalance.getValue() && this.lastDamage < selfDamage * this.damageRatio.getValueFloat()) {
                    return false;
                }

                if (!mc.world.isAir(pos)) {
                    synchronized (this) {
                        this.basePlacePos = null;
                        return false;
                    }
                } else {
                    if (!this.basePlaceTimer.passedMs((long)this.baseDelay.getValue())) {
                        return true;
                    }

                    if (this.detectMining.getValue() && this.isBeingMined(pos)) {
                        return true;
                    }

                    int obsSlot = this.findObsidianSlot();
                    if (obsSlot != -1) {
                        Direction side = BlockUtil.getPlaceSide(pos);
                        if (side == null) {
                            synchronized (this) {
                                this.basePlacePos = null;
                                return false;
                            }
                        } else {
                            int oldSlot = mc.player.getInventory().selectedSlot;
                            if (this.autoSwap.getValue() == AutoCrystalPlus.AutoSwap.Silent) {
                                mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(obsSlot));
                            } else {
                                InventoryUtil.switchToSlot(obsSlot);
                            }

                            BlockUtil.placeBlock(pos, this.rotate.getValue() && this.onPlace.getValue());
                            this.basePlaceTimer.reset();
                            // 垫方块（BasePlace）只是辅助动作，玩家从没要求过手里拿黑曜石，
                            // 所以这里【无条件】换回原槽位——不受 swapBack 控制。
                            // swapBack 只决定"水晶换手"是否收回，不该管辅助方块的还手。
                            // 旧实现把它套在 swapBack 之下，导致 swapBack=false 时
                            // 快捷栏被永久替换成黑曜石（对照 Alien 的 Burrow：那边是无条件 doSwap(oldSlot)）。
                            if (this.autoSwap.getValue() == AutoCrystalPlus.AutoSwap.Silent) {
                                mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(oldSlot));
                            } else {
                                InventoryUtil.switchToSlot(oldSlot);
                            }

                            synchronized (this) {
                                this.basePlacePos = null;
                                return true;
                            }
                        }
                    } else if (this.inventory.getValue()) {
                        obsSlot = this.findObsidianInInventory();
                        if (obsSlot == -1) {
                            synchronized (this) {
                                this.basePlacePos = null;
                                return false;
                            }
                        } else {
                            int oldSelected = mc.player.getInventory().selectedSlot;
                            InventoryUtil.inventorySwap(obsSlot, oldSelected);
                            BlockUtil.placeBlock(pos, this.rotate.getValue() && this.onPlace.getValue());
                            this.basePlaceTimer.reset();
                            // 同上：还回去。inventorySwap 是"再传一次即可换回"的开关式实现
                            // （Alien 的 InventoryUtil.inventorySwap 内部用 lastSlot/lastSelect 记录，
                            //   第二次调用会切回 lastSelect），所以这里必须补上第二次调用。
                            // 旧实现直接 return true 就走人，快捷栏里的黑曜石永远不会被还回背包。
                            InventoryUtil.inventorySwap(obsSlot, oldSelected);

                            synchronized (this) {
                                this.basePlacePos = null;
                                return true;
                            }
                        }
                    } else {
                        synchronized (this) {
                            this.basePlacePos = null;
                            return false;
                        }
                    }
                }
            } else {
                return false;
            }
        }
    }

    private boolean isBeingMined(BlockPos pos) {
        // [修复] 原来是硬编码 return false —— DetectMining 开关（默认 true）恒不生效，
        // 于是基座黑曜石会照样往「敌人正在挖的方块」上放：白给材料，而且放了也活不过一 tick。
        // 项目里早就有现成实现：BreakManager.isMining(BlockPos)（同项目的 AutoCrystal 已在用）。
        return tcp.BREAK.isMining(pos);
    }

    private int findObsidianInInventory() {
        if (mc.player == null) {
            return -1;
        }

        for (int i = 9; i < mc.player.getInventory().size(); i++) {
            if (mc.player.getInventory().getStack(i).getItem() == Items.OBSIDIAN) {
                return i;
            }
        }

        return -1;
    }

    private int findObsidianSlot() {
        if (mc.player == null) {
            return -1;
        }

        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getStack(i).getItem() == Items.OBSIDIAN) {
                return i;
            }
        }

        return -1;
    }

    private boolean findCrystalSlot() {
        return this.getCrystalSlot() != -1;
    }

    @EventListener
    public void onEntitySpawn(EntitySpawnedEvent event) {
        long started = CrystalTrace.isOn() ? System.nanoTime() : 0;
        try {
        if (nullCheck() || !(event.getEntity() instanceof EndCrystalEntity crystal)) return;
        lifecycle.spawned(crystal.getId(), crystal.getBlockPos().asLong(), System.currentTimeMillis());
        scanCached = false;
        if (instant.getValue() == Instant.Off) return;
        if (!validTarget(target)) return;
        refreshThresholds();
        // 快路只验证新实体，不等全量扫描，也不新增延迟。
        if (tryAttackCrystal(crystal, true) && instant.getValue() == Instant.Always && crystalPos != null) doPlace(crystalPos);
        } finally { if (started != 0) CrystalTrace.instantNanos(System.nanoTime() - started); }
    }

    @EventListener
    public void onCrystalPacketReceive(PacketEvent.Receive event) {
        if (event.getPacket() instanceof BlockUpdateS2CPacket || event.getPacket() instanceof ChunkDeltaUpdateS2CPacket) blockRevision++;
        else if (event.getPacket() instanceof EntitiesDestroyS2CPacket packet) {
            for (int id : packet.getEntityIds()) lifecycle.disappeared(id, System.currentTimeMillis());
            blockRevision++;
        }
    }

    @EventListener
    public void onCrystalPacketSent(PacketEvent.Sent event) {
        if (event.getPacket() == attackInFlight) {
            lifecycle.attackSent(attackEntityId, System.currentTimeMillis()); attackConfirmed = true;
        }
        if (crystalPlaceInFlight && placeInFlight != null && event.getPacket() instanceof PlayerInteractBlockC2SPacket) {
            lifecycle.placed(placeInFlight.asLong(), System.currentTimeMillis());
            syncPos = placeInFlight; placeTimer.reset(); CrystalTrace.action("放包");
        }
    }

    @EventListener
    public void onRotate(RotationEvent event) {
        if (this.rotate.getValue() && this.yawStep.getValue()) {
            if (!this.shouldPause()) {
                Vec3d currentDirectionVec = this.directionVec;
                PlayerEntity currentTarget = this.target;
                if (currentDirectionVec != null && currentTarget != null && !this.noPosTimer.passedMs(1000.0)) {
                    if (tcp.ROTATION != null && this.checkLook.getValue() && tcp.ROTATION.inFov(currentDirectionVec, this.fov.getValueFloat())) {
                        return;
                    }

                    event.setTarget(currentDirectionVec, this.steps.getValueFloat(), this.priority.getValueFloat());
                }
            }
        }
    }

    @Override
    public void onRender3D(MatrixStack matrixStack) {
        if (this.render.getValue()) {
            this.renderTargetESP();
            if (this.renderPos != null) {
                this.targetRenderVec = this.renderPos.down().toCenterPos().add(0.0, -0.5, 0.0);
                this.noPosTimer.reset();
            }

            if (this.fade.getValue()) {
                double targetFade = this.noPosTimer.passedMs(500.0) ? 0.0 : 1.0;
                this.currentFade = AnimateUtil.animate(this.currentFade, targetFade, this.fadeSpeed.getValue() / 10.0);
            } else {
                this.currentFade = this.noPosTimer.passedMs(500.0) ? 0.0 : 1.0;
            }

            if (this.currentFade <= 0.01) {
                this.curRenderVec = null;
            } else if (this.targetRenderVec != null) {
                if (this.curRenderVec != null && this.slideSpeed.getValue() < 1.0) {
                    this.curRenderVec = new Vec3d(
                        AnimateUtil.animate(this.curRenderVec.x, this.targetRenderVec.x, this.slideSpeed.getValue() / 10.0),
                        AnimateUtil.animate(this.curRenderVec.y, this.targetRenderVec.y, this.slideSpeed.getValue() / 10.0),
                        AnimateUtil.animate(this.curRenderVec.z, this.targetRenderVec.z, this.slideSpeed.getValue() / 10.0)
                    );
                } else {
                    this.curRenderVec = this.targetRenderVec;
                }

                int fillAlpha = (int)(this.fill.getValue().getAlpha() * this.currentFade);
                int outlineAlpha = (int)(this.outline.getValue().getAlpha() * this.currentFade);
                Color fillColor = ColorUtil.injectAlpha(this.fill.getValue(), fillAlpha);
                Color outlineColor = ColorUtil.injectAlpha(this.outline.getValue(), outlineAlpha);
                switch ((AutoCrystalPlus.RenderMode)this.renderMode.getValue()) {
                    case Box: {
                        Box box = new Box(
                            this.curRenderVec.x - 0.5,
                            this.curRenderVec.y,
                            this.curRenderVec.z - 0.5,
                            this.curRenderVec.x + 0.5,
                            this.curRenderVec.y + 1.0,
                            this.curRenderVec.z + 0.5
                        );
                        Render3DUtil.draw3DBox(matrixStack, box, fillColor, outlineColor, true, true, this.lineWidth.getValueFloat());
                        break;
                    }
                    case Surface: {
                        double height = this.surfaceHeight.getValue();
                        Box box = new Box(
                            this.curRenderVec.x - 0.5,
                            this.curRenderVec.y,
                            this.curRenderVec.z - 0.5,
                            this.curRenderVec.x + 0.5,
                            this.curRenderVec.y + height,
                            this.curRenderVec.z + 0.5
                        );
                        Render3DUtil.draw3DBox(matrixStack, box, fillColor, outlineColor, true, true, this.lineWidth.getValueFloat());
                    }
                }

                if (this.showDamage.getValue() && this.lastDamage > 0.0F && !this.noPosTimer.passedMs(500.0)) {
                    int textAlpha = (int)(this.textColor.getValue().getAlpha() * this.currentFade);
                    Color damageTextColor = ColorUtil.injectAlpha(this.textColor.getValue(), textAlpha);
                    Render3DUtil.drawText3D(this.df.format(this.lastDamage), this.curRenderVec.add(0.0, 0.3, 0.0), damageTextColor);
                }
            }
        }
    }

    private void renderTargetESP() {
        PlayerEntity lockedTarget = null;
        if (this.targetESP.getValue() && mc.player != null) {
            lockedTarget = this.target;
            if (lockedTarget != null && mc.player.distanceTo(lockedTarget) > this.targetRange.getValueFloat()) {
                lockedTarget = null;
            }
        }

        this.updateTargetESPTransition(lockedTarget);
        if (this.targetESPPreviousTarget != null && this.targetESPPreviousFade > 0.01) {
            CaptureMark.render(this.targetESPPreviousTarget, this.getTargetESPColor(this.targetESPPreviousFade));
        }

        if (this.targetESPCurrentTarget != null && this.targetESPCurrentFade > 0.01) {
            CaptureMark.render(this.targetESPCurrentTarget, this.getTargetESPColor(this.targetESPCurrentFade));
        }
    }

    private void updateTargetESPTransition(PlayerEntity lockedTarget) {
        if (this.targetESPCurrentTarget != lockedTarget) {
            this.targetESPPreviousTarget = this.targetESPCurrentTarget;
            this.targetESPPreviousFade = this.targetESPCurrentFade;
            this.targetESPCurrentTarget = lockedTarget;
            this.targetESPCurrentFade = 0.0;
        }

        double speed = this.targetESPFadeSpeed.getValue() / 10.0;
        if (this.targetESPCurrentTarget != null) {
            this.targetESPCurrentFade = AnimateUtil.animate(this.targetESPCurrentFade, 1.0, speed);
        } else {
            this.targetESPCurrentFade = 0.0;
        }

        if (this.targetESPPreviousTarget != null) {
            this.targetESPPreviousFade = AnimateUtil.animate(this.targetESPPreviousFade, 0.0, speed);
            if (this.targetESPPreviousFade <= 0.01) {
                this.targetESPPreviousTarget = null;
                this.targetESPPreviousFade = 0.0;
            }
        }
    }

    private Color getTargetESPColor(double fade) {
        Color base = this.targetESPColor.getValue();
        int alpha = (int)Math.max(0.0, Math.min(255.0, base.getAlpha() * fade));
        return ColorUtil.injectAlpha(base, alpha);
    }

    private boolean shouldPause() {
        // 自动补充放盒子 / 开盒期间必须让路。
        // 它是静默换槽 + 抢准星 + 直接发交互包，和补给的"换盒子到手上再点方块"叠在一起
        // 会互相踩：方块放不出去、盒子点不开、界面被服务端关掉后客户端还留着 —— 假背包。
        if (AutoRegear.INSTANCE != null && AutoRegear.INSTANCE.isOn()
                && AutoRegear.INSTANCE.pauseCrystal.getValue() && AutoRegear.isBusy()) {
            return true;
        }
        if (this.pausePhase.getValue() && Phase.INSTANCE != null && Phase.INSTANCE.isOn()) {
            return true;
        }
        if (this.pausePush.getValue() && AutoPush.INSTANCE != null && AutoPush.INSTANCE.isOn()) {
            return true;
        }
        if (this.pauseCombatUse.getValue() && this.isHoldingCombatItem() && mc.options.useKey.isPressed()) {
            return true;
        }
        if (this.pauseEating.getValue() && mc.player.isUsingItem()) {
            return true;
        } else if (this.isEatingApple()) {
            return true;
        } else {
            return this.pauseHealth.getValue() > 0.0 && EntityUtil.getHealth(mc.player) <= this.pauseHealth.getValue()
                ? true
                : this.preferHoleKick.getValue() && this.isHoleKickActive();
        }
    }


    /**
     * [适配] Alien 的 HoleKick / HoleKickTest 两个模块在 TCPHack 中不存在。
     * 移植时若没有对应模块，此开关退化为恒定 false，不引入额外依赖。
     * 如果以后补上 HoleKick，只要在这里接上即可，不用改 shouldPause 的逻辑。
     */
    private boolean isHoleKickActive() {
        return false;
    }

    /** 手上（主/副）是不是"按右键就不能同时打水晶"的物品 */
    private boolean isHoldingCombatItem() {
        if (mc.player == null) {
            return false;
        }
        return this.isCombatItem(mc.player.getMainHandStack().getItem()) || this.isCombatItem(mc.player.getOffHandStack().getItem());
    }

    private boolean isCombatItem(Item item) {
        return item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE || item == Items.CHORUS_FRUIT
            || item == Items.POTION || item == Items.BOW || item == Items.CROSSBOW || item == Items.TRIDENT
            || item == Items.ENDER_PEARL || item == Items.EXPERIENCE_BOTTLE;
    }

    private boolean isEatingApple() {
        if (mc.player == null || mc.options == null) {
            return false;
        } else if (!mc.options.useKey.isPressed()) {
            return false;
        } else {
            return mc.player.getMainHandStack().isOf(Items.GOLDEN_APPLE) || mc.player.getMainHandStack().isOf(Items.ENCHANTED_GOLDEN_APPLE)
                ? true
                : mc.player.getOffHandStack().isOf(Items.GOLDEN_APPLE) || mc.player.getOffHandStack().isOf(Items.ENCHANTED_GOLDEN_APPLE);
        }
    }

    private boolean validTarget(PlayerEntity player) {
        return player != null && player != mc.player && player.isAlive() && !player.isSpectator()
            && mc.player.squaredDistanceTo(player) <= targetRange.getValue() * targetRange.getValue()
            && (!antiFriendKill.getValue() || !tcp.FRIEND.isFriend(player)) && (!ignoreNakeds.getValue() || !isNaked(player));
    }

    private PlayerEntity findTarget() {
        // 一次玩家枚举，最多三个候选；只对已有点评估，不为每个人扫球体。
        PlayerEntity[] shortlist = new PlayerEntity[3];
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (!validTarget(player)) continue;
            for (int index = 0; index < shortlist.length; index++) {
                if (shortlist[index] == null || mc.player.squaredDistanceTo(player) < mc.player.squaredDistanceTo(shortlist[index])) {
                    for (int k = shortlist.length - 1; k > index; k--) shortlist[k] = shortlist[k - 1];
                    shortlist[index] = player; break;
                }
            }
        }
        emptyTargets.values().removeIf(time -> System.currentTimeMillis() - time >= 250);
        PlayerEntity best = validTarget(target) ? target : null;
        float bestScore = best == null ? Float.NEGATIVE_INFINITY : targetScore(best);
        for (PlayerEntity candidate : shortlist) {
            if (candidate == null || candidate == best) continue;
            float score = targetScore(candidate);
            if (score > bestScore + (best == target ? 3 : 0)) { best = candidate; bestScore = score; }
        }
        return best;
    }

    private float targetScore(PlayerEntity player) {
        float score = -(float)mc.player.distanceTo(player) - (emptyTargets.containsKey(player.getId()) ? 1000 : 0);
        if (crystalPos != null) {
            Vec3d explosion = new Vec3d(crystalPos.getX() + .5, crystalPos.getY(), crystalPos.getZ() + .5);
            float damage = calculatePredictedDamage(explosion, player, getPredictedPos(player), crystalPos.down());
            score += damage * 10;
            if (damage >= EntityUtil.getHealth(player)) score += 500;
        } else {
            // 无旧点时每目标最多五个种子，只扫最终获选目标的一次完整球体。
            BlockPos origin = player.getBlockPos();
            BlockPos[] seeds = {origin, origin.north(), origin.south(), origin.east(), origin.west()};
            float bestDamage = 0;
            Vec3d prediction = getPredictedPos(player);
            for (BlockPos seed : seeds) {
                if (!canPlaceCrystal(seed, true, false) || !canTouch(seed.down())) continue;
                Vec3d explosion = new Vec3d(seed.getX() + .5, seed.getY(), seed.getZ() + .5);
                bestDamage = Math.max(bestDamage, calculatePredictedDamage(explosion, player, prediction, seed.down()));
            }
            score += bestDamage * 10;
        }
        return score;
    }

    private boolean isNaked(PlayerEntity player) {
        int armorCount = 0;

        for (ItemStack armor : player.getArmorItems()) {
            if (!armor.isEmpty()) {
                armorCount++;
            }
        }

        return armorCount == 0;
    }

    /** 手上 / 快捷栏 / 背包里还有没有水晶可以放（给扫描做前置短路用） */
    private boolean hasCrystalForPlace() {
        if (mc.player == null) {
            return false;
        }
        if (mc.player.getMainHandStack().isOf(Items.END_CRYSTAL) || mc.player.getOffHandStack().isOf(Items.END_CRYSTAL)) {
            return true;
        }
        return this.getCrystalSlot() != -1 || InventoryUtil.findItemInventorySlot(Items.END_CRYSTAL) != -1;
    }

    /**
     * OnlyHold 的判定必须是「能不能拿到水晶」，而不是「此刻手里有没有水晶」。
     *
     * 旧实现只查主手/副手，而自动换手默认是 Silent：静默换手只发
     * UpdateSelectedSlotC2SPacket，客户端的 selectedSlot 根本不会变，
     * 所以主手永远不是水晶 —— 这个兜底引爆被无条件 return 掉。
     * 表现就是用户报的「站原地炸一会儿之后只放不爆」。
     *
     * 现在改成：主手/副手是水晶，或者快捷栏/背包里还有水晶，都算「能拿到」，
     * 与 AlienV4 里 OnlyHold 的语义一致。
     */
    private boolean canObtainCrystal() {
        if (mc.player == null) {
            return false;
        }
        if (mc.player.getMainHandStack().isOf(Items.END_CRYSTAL) || mc.player.getOffHandStack().isOf(Items.END_CRYSTAL)) {
            return true;
        }
        return this.getCrystalSlot() != -1 || InventoryUtil.findItemInventorySlot(Items.END_CRYSTAL) != -1;
    }

    /**
     * 引爆成功后补网。
     *
     * <p>三个引爆点里只挂两处：自己放的水晶（"爆"）与服务端回执那条即时链路。
     * <b>敌方水晶反制那一处刻意不挂</b> —— 拆对面的水晶是防守动作，
     * 顺手糊一张网只会浪费蜘蛛网、还挡住自己下一颗水晶的放置面。
     */
    private void postBreakWeb(PlayerEntity target) {
        if (!this.postWeb.getValue() || target == null || !target.isAlive()) {
            return;
        }
        if (!this.postWebTimer.passed((long)this.postWebDelay.getValue())) {
            return;
        }
        if (AutoWeb.forceWebOn(target)) {
            this.postWebTimer.reset();
        }
    }

    private void doBreak(BlockPos pos) {
        if (pos == null || nullCheck()) return;
        for (EndCrystalEntity crystal : BlockUtil.getEndCrystals(new Box(pos).expand(1))) if (tryAttackCrystal(crystal, false)) return;
    }

    /** 三条入口共用全部否决，Instant 保留原有免等待语义。 */
    private boolean tryAttackCrystal(EndCrystalEntity crystal, boolean instantPath) {
        if (nullCheck() || mc.getNetworkHandler() == null || !breakCrystal.getValue() || shouldPause()
            || crystal == null || !crystal.isAlive() || !validTarget(target)) return false;
        lifecycle.spawned(crystal.getId(), crystal.getBlockPos().asLong(), System.currentTimeMillis());
        if (lifecycle.attacked(crystal.getId(), System.currentTimeMillis())) { CrystalTrace.skip("同实体去重"); return false; }
        boolean own = isOwnCrystal(crystal);
        if (!own && !enemyCrystals.getValue()) return false;
        if (onlyHold.getValue() && !canObtainCrystal()) return false;
        Vec3d pos = crystal.getPos();
        double distance = mc.player.getEyePos().distanceTo(pos);
        if (distance > breakRange.getValue() || (!canSeePos(pos) && distance > breakWallRange.getValue())) return false;
        float damage = calculatePredictedDamage(pos, target, getPredictedPos(target));
        float self = calculatePredictedDamage(pos, mc.player, getPredictedSelfPos());
        if (!passesBreakVeto(damage, self)) { CrystalTrace.skip("引爆伤害否决"); return false; }
        if (!instantPath && !breakTimer.passedMs(breakDelayMs(self))) return false;
        if (rotate.getValue() && onBreak.getValue() && !faceVector(pos)) return false;
        attackInFlight = PlayerInteractEntityC2SPacket.attack(crystal, mc.player.isSneaking());
        attackEntityId = crystal.getId(); attackConfirmed = false;
        try { mc.getNetworkHandler().sendPacket(attackInFlight); } finally { attackInFlight = null; }
        if (!attackConfirmed) return false;
        breakTimer.reset(); noPosTimer.reset();
        CrystalTrace.action(instantPath ? "即时爆" : own ? "爆" : "爆敌");
        mc.player.resetLastAttackedTicks();
        if (swingMode.getValue() != SwingMode.None) mc.player.swingHand(Hand.MAIN_HAND);
        // 本地隐藏不释放服务端占位。
        if (inhibit.getValue()) mc.world.removeEntity(crystal.getId(), RemovalReason.KILLED);
        if (own) postBreakWeb(target);
        return true;
    }

    /**
     * 引爆/攻击一颗水晶前的两道闸门（<b>单一来源</b>，doBreak 与敌方水晶反制共用）。
     *
     * <p>逐行对齐参考实现 {@code Class_1029.method_2} 的后半段：
     * <ol>
     *   <li>伤害必须过门槛 —— 门槛来自 {@link #refreshThresholds()}（含黑曜石堆 / FacePlace / 传送门特例）；</li>
     *   <li>自伤不能超上限 —— {@code BreakMaxSelfDamage}；</li>
     *   <li>开了自杀保护时，自伤不能摸到自己的血线 —— 我们比参考实现多留 2 点余量，
     *       这是<b>刻意</b>的保守（见文档 4.1.2 差异 1，等业主裁决）。</li>
     * </ol>
     *
     * <p>注意这里的顺序<b>不是</b>参考实现的顺序（它先判自杀风险再判击杀），
     * 但两条规则互不干涉、结果等价，所以保持现状更省事。
     */
    private boolean passesBreakVeto(float targetDamage, float selfDamage) {
        if (targetDamage < Math.min(this.tickBreakThreshold, EntityUtil.getHealth(this.target))) {
            return false;
        }
        if (selfDamage > this.breakMaxSelfDamage.getValueFloat()) {
            return false;
        }
        return !this.antiSuicide.getValue() || !(selfDamage >= EntityUtil.getHealth(mc.player) - this.selfReserve.getValueFloat());
    }

    /** 独立引爆选点：自有实体始终评估，外来实体仅 EnemyCrystals 开启时评估。 */
    private void breakEnemyCrystals() {
        if (nullCheck() || !breakCrystal.getValue() || target == null) return;
        EndCrystalEntity best = null;
        float bestScore = Float.NEGATIVE_INFINITY;
        Vec3d predictedTarget = getPredictedPos(target), predictedSelf = getPredictedSelfPos();
        for (EndCrystalEntity crystal : BlockUtil.getEndCrystals(mc.player.getBoundingBox().expand(breakRange.getValue() + 1))) {
            lifecycle.spawned(crystal.getId(), crystal.getBlockPos().asLong(), System.currentTimeMillis());
            if (!crystal.isAlive() || lifecycle.attacked(crystal.getId(), System.currentTimeMillis()) || (!isOwnCrystal(crystal) && !enemyCrystals.getValue())) continue;
            double distance = mc.player.getEyePos().distanceTo(crystal.getPos());
            if (distance > breakRange.getValue()) continue;
            boolean visible = canSeePos(crystal.getPos());
            if (!visible && distance > breakWallRange.getValue()) continue;
            float damage = calculatePredictedDamage(crystal.getPos(), target, predictedTarget);
            float self = calculatePredictedDamage(crystal.getPos(), mc.player, predictedSelf);
            if (!passesBreakVeto(damage, self)) continue;
            float score = getDamageScore(damage, self, EntityUtil.getHealth(target), isFacePlacing(target), visible, distance);
            if (score > bestScore) { best = crystal; bestScore = score; }
        }
        if (best != null && tryAttackCrystal(best, false) && isOwnCrystal(best)
            && instant.getValue() != Instant.Off && crystalPos != null) doPlace(crystalPos);
    }

    private boolean isOwnCrystal(EndCrystalEntity crystal) { return lifecycle.own(crystal.getId()); }

    private void doPlace(BlockPos pos) {
        if (pos == null || nullCheck() || shouldPause() || target == null || lifecycle.occupied(pos.asLong(), System.currentTimeMillis())
            || !canPlaceCrystal(pos, false, true) || evaluateSelected(pos, target, false) == null) return;
        if (pos != null && mc.world != null && mc.player != null) {
            this.noPosTimer.reset();
            if (this.place.getValue()) {
                if (!this.pauseEating.getValue() || !mc.player.isUsingItem()) {
                    boolean hasCrystal = mc.player.getMainHandStack().getItem().equals(Items.END_CRYSTAL)
                        || mc.player.getOffHandStack().getItem().equals(Items.END_CRYSTAL);
                    if (hasCrystal || this.findCrystalSlot()) {
                        BlockPos obsPos = pos.down();
                        if (this.canTouch(obsPos)) {
                            Direction facing = BlockUtil.getClickSide(obsPos);
                            if (facing == null) {
                                facing = Direction.UP;
                            }

                            Vec3d vec = obsPos.toCenterPos()
                                .add(facing.getVector().getX() * 0.5, facing.getVector().getY() * 0.5, facing.getVector().getZ() * 0.5);
                            if (!this.rotate.getValue() || !this.onPlace.getValue() || this.faceVector(vec)) {
                                if (this.placeTimer.passedMs(this.placeDelayMs())) {
                                    if (hasCrystal) {

                                        CrystalTrace.action("放");
                                        this.placeCrystal(pos);
                                    } else {
                                        int crystalSlot = this.getCrystalSlot();
                                        if (crystalSlot == -1) {
                                            return;
                                        }

                                        boolean silent = this.autoSwap.getValue() == AutoCrystalPlus.AutoSwap.Silent;
                                        if (silent && this.latchHolds(crystalSlot)) {
                                            // 快路径：服务端早就被锁在水晶槽上了，这一颗水晶一个换槽包都不发。
                                            // 主手能多快，鬼手就能多快 —— 这是「同速」的唯一来源。
                                            this.silentLatchIdle.reset();
                                            CrystalTrace.action("放");
                                            this.placeCrystal(pos);
                                        } else {
                                            // 防御：锁存若停在别的槽上（理论上 handleSilentCrystal 每 tick 会清），
                                            // 这里先还槽，否则静默换手会因"本地槽 == 水晶槽"而不发包，
                                            // 服务端继续拿着旧槽的东西 —— 放置静默失败。
                                            if (silent && this.isSilentCrystalActive && this.silentCrystalSlot != crystalSlot) {
                                                this.disableSilentCrystal();
                                            }
                                            int oldSlot = mc.player.getInventory().selectedSlot;
                                            boolean swapped = false;
                                            if (silent) {
                                                swapped = this.silentSwapTo(crystalSlot);
                                            } else {
                                                InventoryUtil.switchToSlot(crystalSlot);
                                            }

                                            try {
                                                CrystalTrace.action("放");
                                                this.placeCrystal(pos);
                                            } finally {
                                                // 静默分支的收尾有两种：
                                                //   • 锁存可用 → 不换回。服务端留在水晶槽上，下一颗走快路径（0 包）。
                                                //     代价是"服务端手持 ≠ 客户端手持"，由空闲回收 + 切槽作废兜底。
                                                //   • 锁存不可用 → 必须换回：漏掉一次，服务端会永久认为你拿着水晶
                                                //     （见下面那段注释）。
                                                if (silent) {
                                                    if (swapped && this.silentLatchEnabled()) {
                                                        this.silentCrystalSlot = crystalSlot;
                                                        this.isSilentCrystalActive = true;
                                                        this.silentLatchIdle.reset();
                                                    } else if (swapped) {
                                                        mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(oldSlot));
                                                    }
                                                } else if (this.swapBack.getValue()) {
                                                    InventoryUtil.switchToSlot(oldSlot);
                                                }
                                            }
                                        }
                                        // 【关于"不换回"】静默换手只发 UpdateSelectedSlotC2SPacket，
                                        // 客户端的 selectedSlot 从头到尾没变过，于是"不换回"期间
                                        // 服务端手持 ≠ 客户端手持。这是有意的，但必须有兜底：
                                        //   • 空闲 SILENT_LATCH_IDLE_MS → runTick 里自动还槽
                                        //   • 任何真实切槽（含 Burrow / AutoRegear 的 switchToSlot）
                                        //     会被 onPacketSend 看到并立刻作废锁存
                                        // 缺了这两条，服务端就会永久认为你拿着水晶：方块放不出去
                                        // （「ACP 一开好多功能用不了」的老根因）、吃东西/放方块全部错位。
                                        //
                                        // swapBack 打开时 silentLatchEnabled() 为假，这里走的就是
                                        // 逐次换回的老路径 —— 用户要的稳定优先。
                                    }

                                    this.renderPos = pos;
                                    this.crystalPos = pos;
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * 静默换手（对齐 Mio {@code PlayerUtil.method_9} 的写法）。
     *
     * <p>参考实现的判断是 {@code if (force || currentSelected != slot) sendPacket(...)} ——
     * <b>只在槽位真的不同时才发包</b>。原实现每次放置都无条件发一对
     * {@code UpdateSelectedSlotC2SPacket}（切过去 + 切回来）：
     * <ul>
     *   <li>手上本来就是水晶槽时，两个包纯属多余；</li>
     *   <li>20 次/秒的放置 = 40 个换槽包/秒，服务端的"当前手持物"被来回刷，
     *       反作弊眼里这是很扎眼的异常；</li>
     *   <li>来回刷还会让"服务端认为你拿着什么"与客户端短暂错位。</li>
     * </ul>
     *
     * @return true 表示这次真的切了槽（调用方据此决定要不要换回）
     */
    private boolean silentSwapTo(int slot) {
        if (mc.player == null || mc.getNetworkHandler() == null) {
            return false;
        }
        if (mc.player.getInventory().selectedSlot == slot) {
            return false;
        }
        mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
        return true;
    }

    private boolean faceVector(Vec3d targetVec) {
        if (targetVec == null || mc.player == null) {
            return false;
        }

        if (!this.yawStep.getValue()) {
            // 走带优先级的认领，而不是无条件 lookAt。
            // 同一 tick 内若已有更高优先级的模块（例如 PacketMine 挖掘）认领了视角，
            // 这里就不会把准星抢走，从而保证对方的 attackBlock 打在正确方向上。
            // 返回值反映"视角是否真的指向了目标"，调用方据此决定要不要发交互包。
            if (tcp.ROTATION != null) {
                tcp.ROTATION.claimRotation(targetVec, this.priority.getValueFloat());
            }
            // 无论认领是否成功都返回 true：放水晶走的是"带显式命中向量"的交互包
            // （PacketPlace 里 BlockHitResult 已经写死了 side 与 pos），
            // 不依赖客户端当前朝向。因此即便视角被更高优先级的模块占着，
            // 也应该继续放水晶——否则"挖方块时水晶就停了"，得不偿失。
            // 这里的关键收益是：不再无条件把视角从挖掘那边抢走。
            return true;
        } else {
            synchronized (this) {
                this.directionVec = targetVec;
            }

            return tcp.ROTATION != null && tcp.ROTATION.inFov(targetVec, this.fov.getValueFloat()) ? true : !this.checkLook.getValue();
        }
    }

    private void placeCrystal(BlockPos pos) {
        if (pos != null && mc.player != null) {
            boolean offhand = mc.player.getOffHandStack().getItem() == Items.END_CRYSTAL;
            BlockPos obsPos = pos.down();
            Direction facing = BlockUtil.getClickSide(obsPos);
            if (facing == null) {
                facing = Direction.UP;
            }

            SwingSide swing = this.swingMode.getValue() == AutoCrystalPlus.SwingMode.None ? SwingSide.None : SwingSide.All;
            // 标记"这是我们的水晶放置"：交互包路径上有一道通用保护会先还槽
            // （见 onPacketSend → isForeignHandAction），这里必须放行，
            // 否则锁存永远建立不起来，等于把提速又关掉了。
            this.crystalPlaceInFlight = true;
            this.placeInFlight = pos;
            try {
                BlockUtil.clickBlock(obsPos, facing, false, offhand ? Hand.OFF_HAND : Hand.MAIN_HAND, swing);
            } finally {
                this.crystalPlaceInFlight = false;
                this.placeInFlight = null;
            }
        }
    }

    private boolean canBasePlace(BlockPos pos) {
        if (!this.basePlace.getValue()) {
            return false;
        }

        if (!mc.world.isAir(pos)) {
            return false;
        }

        if (this.onlyBelow.getValue() && pos.getY() >= mc.player.getY()) {
            return false;
        }

        Direction side = BlockUtil.getPlaceSide(pos);
        if (side == null) {
            return false;
        }

        BlockPos neighborPos = pos.offset(side);
        if (mc.world.isAir(neighborPos)) {
            return false;
        }

        if (this.findObsidianSlot() == -1) {
            if (!this.inventory.getValue()) {
                return false;
            }

            if (!this.hasObsidianInInventory()) {
                return false;
            }
        }

        return true;
    }

    private boolean hasObsidianInInventory() {
        if (mc.player == null) {
            return false;
        }

        for (int i = 0; i < mc.player.getInventory().size(); i++) {
            if (mc.player.getInventory().getStack(i).getItem() == Items.OBSIDIAN) {
                return true;
            }
        }

        return false;
    }

    private boolean isValidBase(BlockPos pos) {
        return mc.world.getBlockState(pos).getBlock() == Blocks.OBSIDIAN || mc.world.getBlockState(pos).getBlock() == Blocks.BEDROCK;
    }

    public boolean canPlaceCrystal(BlockPos pos, boolean ignoreCrystal, boolean ignoreItem) {
        if (pos != null && mc.world != null) {
            if (!ignoreCrystal && lifecycle.occupied(pos.asLong(), System.currentTimeMillis())) return false;
            BlockPos obsPos = pos.down();
            BlockPos boost = pos;
            BlockPos boost2 = pos.up();
            if (BlockUtil.getBlock(obsPos) != Blocks.BEDROCK && BlockUtil.getBlock(obsPos) != Blocks.OBSIDIAN) {
                return false;
            } else if (BlockUtil.getClickSideStrict(obsPos) == null) {
                return false;
            } else if (!this.noEntityBlockCrystal(boost, ignoreCrystal, ignoreItem)) {
                return false;
            } else if (!this.noEntityBlockCrystal(boost2, ignoreCrystal, ignoreItem)) {
                return false;
            } else {
                return mc.world.isAir(boost) || BlockUtil.hasCrystal(boost) && BlockUtil.getBlock(boost) == Blocks.FIRE
                    ? ClientSetting.INSTANCE == null || !ClientSetting.INSTANCE.lowVersion.getValue() || mc.world.isAir(boost2)
                    : false;
            }
        } else {
            return false;
        }
    }

    private boolean noEntityBlockCrystal(BlockPos pos, boolean ignoreCrystal, boolean ignoreItem) {
        if (pos != null && mc.world != null && mc.player != null) {
            List<Entity> entities = BlockUtil.getEntities(new Box(pos));
            if (entities == null) {
                return true;
            }

            for (Entity entity : entities) {
                if (entity != null
                    && entity.isAlive()
                    && (!(entity instanceof ItemEntity) || !ignoreItem)
                    && (
                        !(entity instanceof EndCrystalEntity)
                            || !ignoreCrystal
                            || !mc.player.canSee(entity) && !(mc.player.getEyePos().distanceTo(entity.getPos()) <= this.wallRange.getValue())
                    )) {
                    return false;
                }
            }

            return true;
        } else {
            return false;
        }
    }

    private boolean canTouch(BlockPos pos) {
        if (pos != null && mc.player != null) {
            Direction side = BlockUtil.getClickSideStrict(pos);
            if (side == null) {
                return false;
            }

            Vec3d targetVec = pos.toCenterPos().add(side.getVector().getX() * 0.5, side.getVector().getY() * 0.5, side.getVector().getZ() * 0.5);
            return targetVec.distanceTo(mc.player.getEyePos()) <= this.placeRange.getValue();
        } else {
            return false;
        }
    }

    private boolean canSeePos(Vec3d pos) {
        if (pos != null && mc.world != null && mc.player != null) {
            Vec3d eyePos = mc.player.getEyePos();
            HitResult result = mc.world.raycast(new RaycastContext(eyePos, pos, ShapeType.COLLIDER, FluidHandling.NONE, mc.player));
            return result == null || result.getType() == Type.MISS;
        } else {
            return false;
        }
    }

    private float getArmorPercent(PlayerEntity player) {
        if (player == null) {
            return 100.0F;
        }

        float total = 0.0F;
        int count = 0;

        for (ItemStack armor : player.getArmorItems()) {
            if (!armor.isEmpty() && armor.getMaxDamage() > 0) {
                total += (float)(armor.getMaxDamage() - armor.getDamage()) / armor.getMaxDamage() * 100.0F;
                count++;
            }
        }

        return count > 0 ? total / count : 100.0F;
    }

    private int getCrystalSlot() {
        if (mc.player == null) {
            return -1;
        }

        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getStack(i).getItem() == Items.END_CRYSTAL) {
                return i;
            }
        }

        return -1;
    }

    @Override
    public String getInfo() {
        if (this.target != null) {
            String name = this.target.getName().getString();
            double distance = mc.player.distanceTo(this.target);
            return String.format("%.1fm, %s, %.1f", distance, name, this.lastDamage);
        } else {
            return null;
        }
    }

    public float calculateDamage(Vec3d pos, PlayerEntity player, PlayerEntity predict) {
        return ExplosionUtil.calculateDamage(pos, player, predict, 6.0F);
    }

    private float getDamageScore(float targetDamage, float selfDamage, float targetHealth, boolean facePlace, boolean canSee, double distance) {
        float score = targetDamage * 10.0F - selfDamage * 0.4F;
        if (targetDamage >= targetHealth) {
            score += 500.0F;
        }

        if (facePlace) {
            score += 40.0F;
        }

        if (canSee) {
            score += 5.0F;
        }

        return score - (float)distance * 0.05F;
    }

    private boolean isBetterPlaceResult(PlaceResult candidate, float score, PlaceResult current, float currentScore) {
        candidate.score = score;
        return current == null || score > currentScore;
    }

    /** 精算仅用于选中点与旧点，不重扫球体。 */
    private PlaceResult evaluateSelected(BlockPos pos, PlayerEntity player, boolean base) {
        if (base ? !canBasePlace(pos.down()) : !canPlaceCrystal(pos, true, false)) return null;
        if (base && (!mc.world.isAir(pos) || !noEntityBlockCrystal(pos, true, false) || !noEntityBlockCrystal(pos.up(), true, false))) return null;
        Vec3d explosion = new Vec3d(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
        double distance = mc.player.getEyePos().distanceTo(explosion);
        boolean visible = canSeePos(explosion);
        if (distance > placeRange.getValue() || (!visible && distance > wallRange.getValue()) || (!base && !canTouch(pos.down()))) return null;
        float damage = calculatePredictedDamage(explosion, player, getPredictedPos(player), pos.down());
        float self = calculatePredictedDamage(explosion, mc.player, getPredictedSelfPos(), pos.down());
        float health = EntityUtil.getHealth(player);
        boolean kill = damage >= health && !player.getMainHandStack().isOf(Items.TOTEM_OF_UNDYING) && !player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING);
        if (damage < Math.min(tickPlaceThreshold, health) || self > maxSelfDamage.getValue()
            || (antiSuicide.getValue() && self >= EntityUtil.getHealth(mc.player) - selfReserve.getValue())
            || (strictBalance.getValue() && !kill && damage < self * damageRatio.getValue())) return null;
        if (base && (damage < baseMin.getValue() || (self > baseMax.getValue() && damage < overrideMax.getValue()))) return null;
        PlaceResult result = new PlaceResult(pos, damage, self, base);
        result.score = placementScore(player, explosion, damage, self, visible, distance, base);
        return result;
    }

    private float placementScore(PlayerEntity player, Vec3d explosion, float damage, float self, boolean visible, double distance, boolean base) {
        float score = getDamageScore(damage, self, EntityUtil.getHealth(player), isFacePlacing(player), visible, distance);
        Vec3d velocity = player.getVelocity();
        if (velocity.horizontalLengthSquared() > .0025) score += 15 * (float)velocity.normalize().dotProduct(explosion.subtract(player.getPos()).normalize());
        if ((balance.getValue() || (base && baseBalance.getValue())) && damage < self * damageRatio.getValue()) score -= 5;
        return score;
    }

    /**
     * 当前是否处于 face-place 场景。
     *
     * <p>放置端与引爆端都会因此把最低伤害门槛降到 {@link #refreshThresholds()} 里的 0.6 ——
     * 两端必须共用**同一个判定和同一个门槛**，否则就会出现"放得下、却拒绝引爆"，
     * 也就是业主报的「只放不爆」：放的那一下门槛被调低，引爆那一下却还卡在
     * {@code breakMinDamage}（默认 3.0），于是低伤害水晶被放下去后一直杵着不动。
     */
    private boolean isFacePlacing(PlayerEntity player) {
        if (player == null) {
            return false;
        }
        return EntityUtil.getHealth(player) <= this.facePlaceHealth.getValue()
            || this.getArmorPercent(player) <= this.armorThreshold.getValue();
    }

    /** 放位延迟：Smart 打开时不等待（对齐参考实现） */
    private long placeDelayMs() {
        return this.smart.getValue() ? 0L : (long) this.placeDelay.getValue();
    }

    /**
     * 引爆延迟：Smart 打开时按自伤缩放 —— {@code MaxDelay × (1 − clamp(自伤 / FullDamage))}。
     *
     * @param selfDamageOfCrystal 这一颗水晶对<b>自己</b>的预计伤害（调用点都先算过，直接复用）
     */
    private long breakDelayMs(float selfDamageOfCrystal) {
        if (!this.smart.getValue()) {
            return (long) this.breakDelay.getValue();
        }
        double full = Math.max(1.0, this.fullDamage.getValue());
        double ratio = MathHelper.clamp(selfDamageOfCrystal / full, 0.0, 1.0);
        return (long) (this.maxDelay.getValue() * (1.0 - ratio));
    }

    /**
     * 带速度夹取的预测位置。
     *
     * <p>{@link PredictUtil#getPos} 已包含多步碰撞模拟；击退/瞬移的异常速度仍需限幅，
     * 外推结果就会飞出去很远，于是水晶被扔到天边（人没炸到，还白送一颗）。
     * 这里把「位移总量」夹在 {@code MaxMotionXZ × ticks} / {@code MaxMotionY × ticks} 之内。
     */
    private Vec3d getClampedPredictPos(PlayerEntity player, int ticks) {
        Vec3d now = player.getPos();
        if (ticks <= 0) {
            return now;
        }
        long tick = mc.world.getTime();
        if (predictionTick != tick || predictionRevision != blockRevision) { predictions.clear(); predictionTick = tick; predictionRevision = blockRevision; }
        Prediction cached = predictions.get(player.getId());
        if (cached != null && cached.ticks == ticks && cached.maxXZ == maxMotionXZ.getValue() && cached.maxY == maxMotionY.getValue() && cached.actual.equals(now) && cached.velocity.equals(player.getVelocity())) return cached.predicted;
        Vec3d naive = PredictUtil.getPos(player, ticks);
        double dx = naive.x - now.x;
        double dy = naive.y - now.y;
        double dz = naive.z - now.z;
        double maxXZ = this.maxMotionXZ.getValue() * ticks;
        double maxY = this.maxMotionY.getValue() * ticks;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (maxXZ > 0.0 && horizontal > maxXZ && horizontal > 1.0E-6) {
            double ratio = maxXZ / horizontal;
            dx *= ratio;
            dz *= ratio;
        }
        if (maxY > 0.0) {
            dy = MathHelper.clamp(dy, -maxY, maxY);
        }
        Vec3d result = new Vec3d(now.x + dx, now.y + dy, now.z + dz);
        // PredictUtil 已做多步碰撞；限幅改变终点后再扫掠，防止限幅重新嵌入墙内。
        if (!result.equals(naive)) {
            Vec3d delta = result.subtract(now);
            int steps = Math.min(80, Math.max(1, (int)Math.ceil(delta.length() / .25)));
            Vec3d safe = now;
            for (int step = 1; step <= steps; step++) {
                Vec3d next = now.add(delta.multiply((double)step / steps));
                if (BlockUtil.canCollide(player, player.getBoundingBox().offset(next.subtract(now)))) break;
                safe = next;
            }
            result = safe;
        }
        if (predictions.size() >= 8) predictions.clear();
        predictions.put(player.getId(), new Prediction(now, player.getVelocity(), ticks, maxMotionXZ.getValue(), maxMotionY.getValue(), result));
        CrystalTrace.action("预测计算");
        return result;
    }

    private Vec3d getPredictedPos(PlayerEntity player) {
        if (predictMode.getValue() == PredictMode.None) return player.getPos();
        boolean isFacePlacing = player != null && this.isFacePlacing(player);

        if (isFacePlacing && this.extrapolation.getValue()) {
            int extraTicks;
            if (this.ticks.getValue() == AutoCrystalPlus.Ticks.Auto) {
                extraTicks = this.calculateExtrapolateTicks(player);
            } else {
                extraTicks = 0;
            }

            if (extraTicks > 0) {
                return this.getClampedPredictPos(player, extraTicks);
            }
        }

        if (this.predictMode.getValue() == AutoCrystalPlus.PredictMode.None) {
            return player.getPos();
        }

        int ticks;
        if (this.tickMode.getValue() == AutoCrystalPlus.TickMode.Auto) {
            ticks = this.calculateOptimalPredictTicks(player);
        } else {
            ticks = this.predictTicks.getValueInt();
        }

        return this.getClampedPredictPos(player, ticks);
    }

    private Vec3d getPredictedSelfPos() {
        if (this.predictMode.getValue() == AutoCrystalPlus.PredictMode.None) {
            return mc.player.getPos();
        }

        int ticks;
        if (this.tickMode.getValue() == AutoCrystalPlus.TickMode.Auto) {
            ticks = this.calculateOptimalSelfPredictTicks();
        } else {
            ticks = this.selfPredictTicks.getValueInt();
        }

        return ticks <= 0 ? mc.player.getPos() : this.getClampedPredictPos(mc.player, ticks);
    }

    private int calculateOptimalPredictTicks(PlayerEntity target) {
        if (target != null && mc.player != null) {
            Vec3d velocity = target.getVelocity();
            double horizontalSpeed = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
            double distance = mc.player.distanceTo(target);
            int baseTicks = 3;
            if (horizontalSpeed > 0.5) {
                baseTicks = 8;
            } else if (horizontalSpeed > 0.35) {
                baseTicks = 6;
            } else if (horizontalSpeed > 0.25) {
                baseTicks = 5;
            } else if (horizontalSpeed > 0.15) {
                baseTicks = 4;
            } else if (horizontalSpeed > 0.08) {
                baseTicks = 3;
            } else if (horizontalSpeed > 0.03) {
                baseTicks = 2;
            } else {
                baseTicks = 1;
            }

            if (distance > 10.0) {
                baseTicks += 3;
            } else if (distance > 7.0) {
                baseTicks += 2;
            } else if (distance > 5.0) {
                baseTicks++;
            } else if (distance < 3.0) {
                baseTicks = Math.max(2, baseTicks - 1);
            }

            if (!target.isOnGround()) {
                baseTicks += 2;
                if (velocity.y < -0.3) {
                    baseTicks++;
                }
            }

            if (target.isFallFlying()) {
                baseTicks = Math.max(baseTicks, 10);
                if (horizontalSpeed > 1.0) {
                    baseTicks = 15;
                } else if (horizontalSpeed > 0.7) {
                    baseTicks = 12;
                }
            }

            if (target.isSprinting()) {
                baseTicks++;
            }

            float targetHealth = EntityUtil.getHealth(target);
            if (targetHealth < 10.0F) {
                baseTicks += 2;
            }

            return Math.min(Math.max(baseTicks, 1), 20);
        } else {
            return 4;
        }
    }

    private int calculateExtrapolateTicks(PlayerEntity target) {
        if (target != null && mc.player != null) {
            Vec3d velocity = target.getVelocity();
            double horizontalSpeed = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
            if (horizontalSpeed < 0.03) {
                return 1;
            } else if (horizontalSpeed < 0.1) {
                return 2;
            } else if (horizontalSpeed < 0.2) {
                return 4;
            } else if (horizontalSpeed < 0.35) {
                return 6;
            } else {
                return horizontalSpeed < 0.5 ? 8 : 10;
            }
        } else {
            return 3;
        }
    }

    private int calculateOptimalSelfPredictTicks() {
        if (mc.player == null) {
            return 0;
        } else {
            Vec3d velocity = mc.player.getVelocity();
            double horizontalSpeed = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
            if (horizontalSpeed < 0.03) {
                return 0;
            } else if (horizontalSpeed > 0.5) {
                return 4;
            } else if (horizontalSpeed > 0.35) {
                return 3;
            } else if (horizontalSpeed > 0.25) {
                return 2;
            } else {
                return horizontalSpeed > 0.1 ? 1 : 0;
            }
        }
    }

    /**
     * 缓存复用：满足「同一个目标 + 未超时 + 目标没走远 + 缓存点仍然有效」就直接返回上次的结果。
     *
     * <p>有效性校验刻意只用廉价判定（能不能放 / 有没有实体占位 / 是否还在范围内），
     * 一旦不通过就返回 null 让上层重算 —— 宁可多算一次，也不能放一个已经失效的点。
     */
    private long stateFingerprint(PlayerEntity player) {
        long hash = Objects.hash(blockRevision, currentMinedPos(), player.getHealth(), player.getAbsorptionAmount(),
            player.getArmor(), player.getActiveStatusEffects(), player.getPose(), player.getMainHandStack().getComponents(), player.getOffHandStack().getComponents(),
            mc.player.getHealth(), mc.player.getAbsorptionAmount(), mc.player.getArmor(), mc.player.getActiveStatusEffects(),
            tickPlaceThreshold, tickBreakThreshold, maxSelfDamage.getValue(), selfReserve.getValue(), damageRatio.getValue(), strictBalance.getValue(),
            basePlace.getValue(), baseMin.getValue(), baseMax.getValue(), overrideMax.getValue(), baseBalance.getValue(), onlyBelow.getValue(),
            placeRange.getValue(), wallRange.getValue(), balance.getValue(), antiSuicide.getValue(), miningAware.getValue(), predictMode.getValue(),
            tickMode.getValue(), predictTicks.getValue(), selfPredictTicks.getValue(), extrapolation.getValue(), ticks.getValue(), maxMotionXZ.getValue(), maxMotionY.getValue());
        for (ItemStack armor : player.getArmorItems()) hash = 31 * hash + Objects.hash(armor.getDamage(), armor.getComponents());
        for (ItemStack armor : mc.player.getArmorItems()) hash = 31 * hash + Objects.hash(armor.getDamage(), armor.getComponents());
        return hash;
    }

    private boolean canReuseScan(PlayerEntity player) {
        if (!scanCached || player.getId() != cachedScanTargetId || stateFingerprint(player) != cachedFingerprint) return false;
        long ttl = cachedPlaceResult == null ? Math.min(50, (long)posUpdateDelay.getValue()) : (long)posUpdateDelay.getValue();
        if (System.currentTimeMillis() - cachedScanAt >= ttl) return false;
        double move = scanReuseMove.getValue();
        return player.getPos().squaredDistanceTo(cachedScanTargetPos) <= move * move
            && mc.player.getPos().squaredDistanceTo(cachedScanSelfPos) <= .0625
            && getPredictedPos(player).squaredDistanceTo(cachedTargetPrediction) <= move * move
            && getPredictedSelfPos().squaredDistanceTo(cachedSelfPrediction) <= .0625;
    }
    private Vec3d cachedTargetPrediction, cachedSelfPrediction;
    private void cachePlaceResult(PlaceResult result, PlayerEntity player, Vec3d predictedTarget, Vec3d predictedSelf) {
        cachedPlaceResult = result; cachedScanTargetPos = player.getPos(); cachedScanSelfPos = mc.player.getPos();
        cachedTargetPrediction = predictedTarget; cachedSelfPrediction = predictedSelf;
        cachedScanTargetId = player.getId(); cachedScanAt = System.currentTimeMillis();
        cachedFingerprint = stateFingerprint(player); scanCached = true;
    }


    private AutoCrystalPlus.PlaceResult findBestPlacePos(PlayerEntity target) {
        // [扫描节流] 先看缓存还能不能用 —— 省下的正是这一整圈射线与伤害模拟
        if (canReuseScan(target)) {
            if (cachedPlaceResult == null) { CrystalTrace.action("空缓存命中"); return null; }
            PlaceResult validated = evaluateSelected(cachedPlaceResult.pos, target, cachedPlaceResult.needBasePlace);
            if (validated != null) { CrystalTrace.action("选点缓存命中"); return validated; }
        }
        CrystalTrace.action("全量扫描");

        AutoCrystalPlus.PlaceResult best = null;
        AutoCrystalPlus.PlaceResult bestBasePlace = null;
        float bestScore = Float.NEGATIVE_INFINITY;
        float bestBasePlaceScore = Float.NEGATIVE_INFINITY;
        // 动态门槛（含三个特例），见 refreshThresholds()
        float minDmg = this.tickPlaceThreshold;
        float targetHealth = EntityUtil.getHealth(target);

        Vec3d predictedTargetPos = this.getPredictedPos(target);
        Vec3d predictedSelfPos = this.getPredictedSelfPos();
        // 爆炸 DamageSource 每 tick 建一次，扫描里复用 —— 几千次候选点不再各自新建
        DamageSource explosionSource = mc.world.getDamageSources().explosion(null);

        for (BlockPos crystalPos : BlockUtil.getSphere(this.placeRange.getValueFloat() + 1.0F)) {
            // [遥测] 只做一次静态自增；trace 关闭时是一个立即返回的静态调用，代价可忽略
            CrystalTrace.scanned();
            BlockPos obsPos = crystalPos.down();
            boolean needBasePlace = false;
            if (!this.isValidBase(obsPos)) {
                if (!this.basePlace.getValue() || !this.canBasePlace(obsPos)) {
                    continue;
                }

                needBasePlace = true;
            }

            if ((needBasePlace || this.canPlaceCrystal(crystalPos, true, false))
                && (
                    !needBasePlace
                        || mc.world.isAir(crystalPos)
                            && this.noEntityBlockCrystal(crystalPos, true, false)
                            && this.noEntityBlockCrystal(crystalPos.up(), true, false)
                )
                && (needBasePlace || this.canTouch(obsPos))
                && (!needBasePlace || BlockUtil.getPlaceSide(obsPos) != null)) {
                Vec3d crystalVec = crystalPos.toCenterPos();
                double distance = mc.player.getEyePos().distanceTo(crystalVec);
                if (!(distance > this.placeRange.getValue())) {
                    // [粗筛] 爆炸半径 6 格，伤害在 12 格外归零。目标和自身都够不到的点，
                    // 后面的可见性射线与两次爆炸模拟纯属白算 —— 而那两项正是这一圈里最贵的。
                    if (crystalVec.squaredDistanceTo(predictedTargetPos) > 144.0
                        && crystalVec.squaredDistanceTo(predictedSelfPos) > 144.0) {
                        CrystalTrace.skip("超爆炸半径");
                        continue;
                    }
                    Vec3d explosionPos = new Vec3d(crystalPos.getX() + 0.5, crystalPos.getY(), crystalPos.getZ() + 0.5);
                    // [S1 粗筛] 纯算术上界，打不了任何射线。放在 canSeePos 之前，连可见性射线一起省掉。
                    // 门槛与使用点同源（min(minDmg, 目标血量)）；上界 < 门槛 ⇒ 精算也一定 < 门槛。
                    if (this.s1Prune.getValue()) {
                        float upperBound = DamageUtils.explosionDamageUpperBound(target, predictedTargetPos, explosionPos, 12.0F, explosionSource);
                        if (upperBound < Math.min(minDmg, targetHealth)) {
                            CrystalTrace.skip("S1上界不足");
                            continue;
                        }
                    }
                    boolean canSeeCrystal = this.canSeePos(crystalVec);
                    if (canSeeCrystal || !(distance > this.wallRange.getValue())) {
                        // 把候选点自己的底座传进去：开启 MiningAwareDamage 后它会被强制当作实心块，
                        // 修正"底座此刻还是空气、却按放完黑曜石之后排序"的系统性高估
                        float targetDamage = this.calculatePredictedDamage(explosionPos, target, predictedTargetPos, obsPos);
                        float selfDamage = this.calculatePredictedDamage(explosionPos, mc.player, predictedSelfPos, obsPos);
                        // [决策层] 击杀分级 —— 严格照参考实现的 Class_0247（已逐行读过源码）：
                        //     KILL = 这一发致命 **且目标手里没有图腾** → 打了就是人头
                        //     POP  = 这一发致命 **但目标手里有图腾** → 只是把图腾打出来，不算击杀
                        //     NONE = 不致命
                        //
                        // 只有 KILL 才享受"绕过最低伤害门槛"的放行；**POP 不享受**。
                        // （第 5 轮我先写成了单纯的"伤害 >= 血量"，那会把 POP 也当成 KILL —— 是过头了，
                        //   本轮按参考实现的真实语义收紧。）
                        //
                        // 注意顺序：**自伤保护排在前面**。KILL 只绕过"最低伤害"这一条，
                        // 绝不绕过我方承伤上限与自杀保护 —— 为了一个人头把自己炸死不是我们要的。
                        //
                        // 血量口径也对齐了：EntityUtil.getHealth = 血量 + 吸收，
                        // 与参考实现的 Class_0396.method_2(Entity) 同义。
                        boolean lethal = targetDamage >= targetHealth;
                        boolean targetHasTotem = target.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)
                            || target.getMainHandStack().isOf(Items.TOTEM_OF_UNDYING);
                        // canKill 仍然按参考实现的 KILL 定义（致命且目标无图腾），
                        // 但它现在只用于"比例惩罚"和打分，不再兼任门槛放行 —— 门槛由下面的钳制负责。
                        boolean canKill = lethal && !targetHasTotem;
                        // 门槛再对齐一层：参考实现的 method_34 返回 Math.min(阈值, 目标血量) ——
                        // 也就是「**绝不要求超过致命所需的伤害**」。目标只剩 3 血时门槛自动降到 3，
                        // 这一发打 3 点就能走，不会被 4.5 的默认值挡掉。
                        //
                        // 这一条比我第 5 轮写的"KILL 才放行"更准确：它对 POP（目标有图腾）同样成立，
                        // 因为参考实现钳制的是**门槛本身**，而不是靠击杀状态去开后门。
                        float effectiveMinDmg = Math.min(minDmg, targetHealth);
                        if (!(targetDamage < effectiveMinDmg)
                            && !(selfDamage > this.maxSelfDamage.getValue())
                            && (!this.antiSuicide.getValue() || !(selfDamage >= EntityUtil.getHealth(mc.player) - this.selfReserve.getValueFloat()))) {
                            // [硬否决] 比例不达标就连候选都不算 —— 参考实现的原始行为，默认关。
                            // 注意必须放在算分【之前】：放它进候选池再扣分属于"软惩罚"，是另一档语义。
                            if (this.strictBalance.getValue() && !canKill && targetDamage < selfDamage * this.damageRatio.getValueFloat()) {
                                CrystalTrace.skip("比例否决");
                                continue;
                            }

                            CrystalTrace.accepted();
                            float score = placementScore(target, explosionPos, targetDamage, selfDamage, canSeeCrystal, distance, needBasePlace);

                            if (needBasePlace) {
                                if (!(targetDamage < this.baseMin.getValueFloat())
                                    && (!(selfDamage > this.baseMax.getValueFloat()) || !(targetDamage < this.overrideMax.getValueFloat()))) {
                                    if (this.strictBalance.getValue() && !canKill && targetDamage < selfDamage * this.damageRatio.getValueFloat()) {
                                        continue;
                                    }


                                    AutoCrystalPlus.PlaceResult candidate = new AutoCrystalPlus.PlaceResult(crystalPos, targetDamage, selfDamage, true);
                                    if (this.isBetterPlaceResult(candidate, score, bestBasePlace, bestBasePlaceScore)) {
                                        bestBasePlaceScore = score;
                                        bestBasePlace = candidate;
                                    }
                                }
                            } else {
                                AutoCrystalPlus.PlaceResult candidate = new AutoCrystalPlus.PlaceResult(crystalPos, targetDamage, selfDamage, false);
                                if (this.isBetterPlaceResult(candidate, score, best, bestScore)) {
                                    bestScore = score;
                                    best = candidate;
                                }
                            }
                        }
                    }
                }
            }
        }

        AutoCrystalPlus.PlaceResult chosen = best != null ? best : bestBasePlace;
        if (chosen != null) {
            // 这三个数就是「为什么选它」的全部依据；缺了它们，遥测只能告诉你"放了"，说不出"为什么放"
            CrystalTrace.detail("选点", chosen.pos, chosen.selfDamage, chosen.damage, minDmg);
        }
        // 记下这次扫描（含当时的预测位置），下一次 tick 若条件没变就直接复用，不再重算这一圈
        if (chosen == null) {
            if (emptyTargets.size() >= 8) emptyTargets.clear();
            emptyTargets.put(target.getId(), System.currentTimeMillis());
        } else emptyTargets.remove(target.getId());
        this.cachePlaceResult(chosen, target, predictedTargetPos, predictedSelfPos);
        return chosen;
    }

    /** 本 tick 的放置门槛（已含三个特例，未含"钳到目标血量"那一步） */
    private float tickPlaceThreshold = 4.5F;
    /** 本 tick 的破坏门槛 */
    private float tickBreakThreshold = 3.0F;
    /** 本 tick 附近有没有黑曜石堆 —— 每个候选点都要问一次，所以每 tick 只算一次 */
    private boolean tickObsidianPile;
    private long thresholdTick = Long.MIN_VALUE;

    /**
     * 刷新本 tick 的动态门槛。
     *
     * <p>逐行对照参考实现的 {@code Class_1029.method_34(目标)}：
     * <ul>
     *   <li>附近有<b>黑曜石堆</b>（对方在铺水晶地形）→ 门槛 <b>0.1</b>：地形马上要被铺满，能蹭一点是一点；</li>
     *   <li>满足 <b>FacePlace</b>（目标低血或低甲）→ 门槛 <b>0.6</b>（我们原来硬编码 1.0）；</li>
     *   <li>自己站在<b>下界传送门</b>里 → 门槛 <b>0.6</b>：打一下就可能把人送走，低伤害也值；</li>
     *   <li>其余走设置值。</li>
     * </ul>
     * 参考实现还有一步 {@code Math.min(门槛, 目标血量)} 的钳制，那步在使用点做（见 findBestPlacePos）。
     *
     * <p><b>必须每 tick 只算一次</b>：候选点循环里每个候选都要用门槛，
     * 而黑曜石堆要遍历附近实体，放在循环里就是每 tick 上千次实体遍历。
     */
    private void refreshThresholds() {
        float place = this.minDamage.getValueFloat();
        float brk = this.breakMinDamage.getValueFloat();
        // 黑曜石掉落物全场枚举只在 tick 做，生成快路复用，避免整圈之前阻塞。
        PlayerEntity target = this.target;
        if (this.tickObsidianPile) {
            place = 0.1F;
            brk = 0.1F;
        } else if (target != null && this.isFacePlacing(target)) {
            place = 0.6F;
            brk = 0.6F;
        } else if (this.inNetherPortal()) {
            place = 0.6F;
            brk = 0.6F;
        }
        this.tickPlaceThreshold = place;
        this.tickBreakThreshold = brk;
    }

    /**
     * 附近有没有「黑曜石堆」—— 判定口径照参考实现：数身边 8 格内的黑曜石<b>掉落物</b>，够 8 个就算。
     *
     * <p>语义是"对方正在地上丢黑曜石铺水晶地形"。这种情况下地形很快会被铺满，
     * 蹭伤害的性价比极高，所以门槛直接降到 0.1。
     */
    private boolean hasObsidianPile() {
        if (mc.world == null || mc.player == null) {
            return false;
        }
        int count = 0;
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof ItemEntity item)) {
                continue;
            }
            if (!item.getStack().isOf(Items.OBSIDIAN)) {
                continue;
            }
            if (item.squaredDistanceTo(mc.player) > 64.0) {
                continue;
            }
            if (++count >= 8) {
                return true;
            }
        }
        return false;
    }

    /** 自己是不是站在下界传送门方块里 */
    private boolean inNetherPortal() {
        return mc.player != null && mc.world.getBlockState(mc.player.getBlockPos()).isOf(Blocks.NETHER_PORTAL);
    }

    private float calculatePredictedDamage(Vec3d explosionPos, PlayerEntity player, Vec3d predictedPos) {
        return this.calculatePredictedDamage(explosionPos, player, predictedPos, null);
    }

    /**
     * 预估伤害。
     *
     * @param solidPos 该候选点的底座坐标；传 null 表示不做底座覆写。
     *                 仅在 {@code MiningAwareDamage} 打开时生效。
     */
    private float calculatePredictedDamage(Vec3d explosionPos, PlayerEntity player, Vec3d predictedPos, BlockPos solidPos) {
        if (player.isCreative() || player.isSpectator()) return 0;
        // 关闭时 factory 就是 HIT_FACTORY，两条分支与改动前逐字等价
        DamageUtils.RaycastFactory factory = this.hitFactoryFor(solidPos);
        if (this.predictMode.getValue() == AutoCrystalPlus.PredictMode.None) {
            // 注意：这里必须走带创造模式判定的 5 参重载，不能直接用 6 参的
            // （后者只收坐标与包围盒，会绕过创造模式免伤）
            return DamageUtils.explosionDamage(player, player, explosionPos, 12.0F, factory);
        }

        Box predictedBox = player.getDimensions(player.getPose()).getBoxAt(predictedPos);
        return DamageUtils.explosionDamage(player, predictedPos, predictedBox, explosionPos, 12.0F, factory);
    }

    /**
     * 选出本次伤害估算要用的命中工厂。
     *
     * <p>关闭 {@code MiningAwareDamage} 时返回 {@link DamageUtils#HIT_FACTORY} —— 与改动前完全一致。
     * 打开时才引入两个覆写：正在被挖的方块视为空气，候选点底座强制实心。
     */
    private DamageUtils.RaycastFactory hitFactoryFor(BlockPos solidPos) {
        if (!this.miningAware.getValue()) {
            return DamageUtils.HIT_FACTORY;
        }
        return DamageUtils.getDualHitFactory(this.currentMinedPos(), solidPos);
    }

    /** 本 tick 正在被 PacketMine 挖的方块；没有则返回 null */
    private BlockPos currentMinedPos() {
        PacketMine mine = PacketMine.INSTANCE;
        if (mine == null || !mine.isOn()) {
            return null;
        }
        return PacketMine.getBreakPos();
    }

    private void handleSilentCrystal() {
        if (mc.player != null && mc.getNetworkHandler() != null) {
            if (PacketMine.INSTANCE != null && PacketMine.INSTANCE.isOn() && this.isPacketMineSilentActive()) {
                this.disableSilentCrystal();
            } else {
                int crystalSlot = this.getCrystalSlot();
                if (crystalSlot == -1) {
                    this.disableSilentCrystal();
                } else if (mc.player.getInventory().selectedSlot == crystalSlot) {
                    this.disableSilentCrystal();
                } else {
                    if (!this.isSilentCrystalActive || this.silentCrystalSlot != crystalSlot) {
                        mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(crystalSlot));
                        this.silentCrystalSlot = crystalSlot;
                        this.isSilentCrystalActive = true;
                        // 锁存刚建立也算"活跃"：不重置的话它会立刻被空闲回收判过期，
                        // 变成「每 tick 锁一次、立刻还一次」的包洪流。
                        this.silentLatchIdle.reset();
                    }
                }
            }
        }
    }

    private void disableSilentCrystal() {
        if (this.isSilentCrystalActive && mc.player != null && mc.getNetworkHandler() != null) {
            int realSlot = mc.player.getInventory().selectedSlot;
            // 只有服务端真的被我们带偏了才需要还槽包。
            // 锁存槽 == 本地真实槽时发这一包纯属多余（还会被 NoBadSlot 之类的检查 cancel 掉），
            // 而每 tick 一次的冗余包正是"多余数据包"类反作弊最容易抓的形态。
            if (this.silentCrystalSlot != realSlot) {
                mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(realSlot));
            }
        }
        this.isSilentCrystalActive = false;
        this.silentCrystalSlot = -1;
    }

    /**
     * 静默锁存是否可用：静默换手 + 不要求换回 + 开关打开。
     *
     * <p>Normal 模式（水晶真的被拿到手上）与 SwapBack（用户明确要求每次换回）
     * 都和锁存语义冲突，这两种情况下必须退回逐次换槽。
     */
    private boolean silentLatchEnabled() {
        return this.silentCrystal.getValue()
            && this.autoSwap.getValue() == AutoCrystalPlus.AutoSwap.Silent
            && !this.swapBack.getValue();
    }

    /** 服务端当前是否已经锁在本颗水晶的槽上 —— 命中就能零换槽包直接放。 */
    private boolean latchHolds(int crystalSlot) {
        return this.isSilentCrystalActive && this.silentCrystalSlot == crystalSlot;
    }

    /**
     * PacketMine 是否正在悄悄占用服务端的持有槽。
     *
     * <p><b>[D1 修复]</b> 原实现是反射读 {@code PacketMine.silentSlot} ——
     * 而 PacketMine 里**从来没有这个字段**，反射每次必抛 {@code NoSuchFieldException}，
     * 又被 {@code catch (Exception) { return false; }} 吞掉。
     * 结果是这条「静默挖矿时不抢槽」的保护<b>从头到尾就没生效过</b>：
     * 水晶和挖矿同时改服务端的持有槽，谁后发谁覆盖，表现为水晶放不出来、或者挖矿工具被换掉。
     *
     * <p>现在改成调用 PacketMine 的公开查询，语义与原意一致：
     * 只在它<b>真的</b>处于静默工具切换时才让路。
     */
    private boolean isPacketMineSilentActive() {
        PacketMine mine = PacketMine.INSTANCE;
        return mine != null && mine.isOn() && mine.isSilentSwitching();
    }

    @EventListener
    public void onPacketSend(PacketEvent.Send event) {
        // 【锁存的通用保护】任何"以服务端手持为准"的动作包发出前，先把服务端槽位还回去。
        //
        // 锁存期间服务端认为我们拿着水晶，但客户端屏幕上拿的是别的东西。
        // 若不同步就发这些包，服务端会按"手里是末影水晶"结算：
        //   • 吃东西 / 喝药 / 扔珍珠 / 射箭 → 直接失败（吃了没反应 = 战斗中致命）
        //   • 按 Q 丢物品 → 丢出去的是水晶，客户端却以为丢的是手上那件，两边彻底错位
        //   • 别的模块要在别处放方块 → 放不出去
        // PacketEvent.Send 在 ClientConnection.send 的 HEAD 触发（发包之前），
        // 所以这里补发的还槽包会先落进管道，动作包随后到达 ⇒ 服务端看到的是正确手持。
        if (this.isSilentCrystalActive && !this.restoringServerSlot && !this.crystalPlaceInFlight
            && isForeignHandAction(event.getPacket())) {
            this.restoreServerSlot();
        }

        // 门控用 silentLatchEnabled() 而不是裸开关：Normal / SwapBack 模式下根本没有锁存，
        // 此时任何一次真实切槽都和锁存无关，不该进这个分支。
        if (this.silentLatchEnabled()) {
            if (mc.player != null && mc.getNetworkHandler() != null) {
                if (event.getPacket() instanceof UpdateSelectedSlotC2SPacket) {
                    IUpdateSelectedSlotC2SPacket packet = (IUpdateSelectedSlotC2SPacket)event.getPacket();
                    if (this.isSilentCrystalActive) {
                        if (packet.getSelectedSlot() == this.silentCrystalSlot) {
                            // 这就是我们自己发的静默换手包，忽略
                            return;
                        }
                        // 玩家自己切了槽位，静默状态作废，必须清掉，
                        // 否则 silentCrystalSlot 会一直停在旧值上，后续判断全错。
                        // 旧实现这里第二个 if 的条件和上面完全一样，永远到不了，
                        // 等于状态从来不清 —— 这也是「多余的数据包」怀疑的来源之一。
                        this.isSilentCrystalActive = false;
                        this.silentCrystalSlot = -1;
                    }
                }
            }
        }
    }

    /**
     * 判断这个包是不是"按服务端手持物品结算"的动作。
     *
     * <p>刻意<b>不</b>包含 {@code PlayerInteractEntityC2SPacket}（打人）：攻击每 tick 都在发，
     * 一旦它触发还槽，锁存会被瞬间拆掉，提速也就不存在了；而服务端结算攻击伤害用的是
     * 它自己持有的槽位，与水晶/剑的差别只影响攻击伤害数值，不会让动作失败。
     */
    private static boolean isForeignHandAction(Packet<?> packet) {
        if (packet instanceof PlayerInteractItemC2SPacket) {
            return true;
        }
        if (packet instanceof PlayerInteractBlockC2SPacket) {
            return true;
        }
        if (packet instanceof PlayerActionC2SPacket action) {
            return action.getAction() == PlayerActionC2SPacket.Action.DROP_ITEM
                || action.getAction() == PlayerActionC2SPacket.Action.DROP_ALL_ITEMS;
        }
        return false;
    }

    /**
     * 把服务端槽位恢复到客户端真实槽（只发一包，不改变客户端状态）。
     *
     * <p>与 {@link #disableSilentCrystal()} 的区别：这里<b>先发包再清状态</b>，
     * 并且带 {@link #restoringServerSlot} 递归保护 —— 它只能从 onPacketSend 里调，
     * 否则自己发的包会被自己看到、再触发一次还槽。
     */
    private void restoreServerSlot() {
        if (mc.player != null && mc.getNetworkHandler() != null) {
            int realSlot = mc.player.getInventory().selectedSlot;
            if (this.silentCrystalSlot != realSlot) {
                this.restoringServerSlot = true;
                try {
                    mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(realSlot));
                } finally {
                    this.restoringServerSlot = false;
                }
            }
        }
        this.isSilentCrystalActive = false;
        this.silentCrystalSlot = -1;
    }

    public enum AutoSwap {
        Normal,
        Silent;

    }

    public enum Instant {
        Off,
        Normal,
        Always;

    }

    public enum Page {
        Targeting,
        Rotate,
        Place,
        Break,
        FacePlace,
        Base,
        Predict,
        Render,
        Pause,
        Misc;

    }

    private static class PlaceResult {
        final BlockPos pos;
        final float damage;
        final float selfDamage;
        final boolean needBasePlace;
        float score;

        PlaceResult(BlockPos pos, float damage, float selfDamage) {
            this(pos, damage, selfDamage, false);
        }

        PlaceResult(BlockPos pos, float damage, float selfDamage, boolean needBasePlace) {
            this.pos = pos;
            this.damage = damage;
            this.selfDamage = selfDamage;
            this.needBasePlace = needBasePlace;
        }
    }

    public enum PredictMode {
        None,
        Normal;

    }

    public enum RenderMode {
        Box,
        Surface;

    }

    public enum SwingMode {
        None,
        All,
        MainHand,
        OffHand;

    }

    public enum TickMode {
        Auto,
        Manual;

    }

    public enum Ticks {
        Off,
        Auto;

    }
}
