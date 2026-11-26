// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/player/PacketMine.java
// 加法移植自 AlienV4-Modify-0.9.8：dev.luminous.mod.modules.impl.player.PacketMine
// Alien 版是旧版的严格超集：设置 79 vs 71、方法 30 vs 22、枚举多一个 ToolSwitchMode，
// 旧版没有任何 Alien 缺失的东西，因此直接以此为基础。
//
// 新增能力（旧版完全没有）：
//   ToolSwitch(None/Delay/Silent) 工具切换子系统、SwitchDamage、SilentTest、
//   IgnoreOcclusion 忽略遮挡、FastBypass + PacketDelay、DelayedReset + ResetDelay、
//   setBreakPos(BlockPos) 公开静态方法、resetMining() 统一重置。
//
// 【保留的 TCPHack 专属升级，绝对不要回退】
//   faceVector() 在原版里是 tcp.ROTATION.lookAt(directionVec) 直接转头，
//   TCPHack 改成了 tcp.ROTATION.claimRotation(directionVec, priority)：
//     - PacketMine 的 Priority 默认 80，高于自动水晶的 10，挖掘期间准星不会被抢走
//     - 返回值是真实认领结果：认领失败就不继续挖，否则会打在错误方向上
//   同时保留 Alien 的 isRotating / lastRotationTarget 赋值，供 DelayedReset 使用。
//   因为挖掘是"依赖准星"的操作，改成无脑 return true 会导致挖错方向。
//
// 其余改动：包路径 dev.luminous.* -> team.tcp.*；Alien.XXX -> tcp.XXX。
package team.tcp.mod.modules.impl.player;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClickBlockEvent;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.RotationEvent;
import team.tcp.api.utils.combat.CombatUtil;
import team.tcp.api.utils.math.Easing;
import team.tcp.api.utils.math.FadeUtils;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.player.EntityUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.asm.accessors.IPlayerMoveC2SPacket;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.AntiCheat;
import team.tcp.mod.modules.impl.client.ClientSetting;
import team.tcp.mod.modules.impl.combat.AutoAnchor;
import team.tcp.mod.modules.impl.combat.AutoCrystal;
import team.tcp.mod.modules.impl.combat.CevBreaker;
import team.tcp.mod.modules.impl.combat.Criticals;
import team.tcp.mod.modules.impl.exploit.Blink;
import team.tcp.mod.modules.impl.movement.ElytraFly;
import team.tcp.mod.modules.impl.movement.Velocity;
import team.tcp.mod.modules.settings.enums.SwingSide;
import team.tcp.mod.modules.settings.enums.Timing;
import team.tcp.mod.modules.settings.impl.BindSetting;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.awt.Color;
import java.text.DecimalFormat;
import java.util.Map.Entry;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.AirBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.AirBlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket.Action;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;

public class PacketMine extends Module {
    public static PacketMine INSTANCE;
    public static BlockPos secondPos;
    public static double progress = 0.0;
    private final FadeUtils animationTime = new FadeUtils(1000L);
    private final FadeUtils secondAnim = new FadeUtils(1000L);
    private final DecimalFormat df = new DecimalFormat("0.0");
    private final EnumSetting<PacketMine.Page> page = this.add(new EnumSetting<>("Page", PacketMine.Page.General));
    private final SliderSetting stopDelay = this.add(new SliderSetting("StopDelay", 50.0, 0.0, 500.0, 1.0, () -> this.page.is(PacketMine.Page.General)));
    private final SliderSetting startDelay = this.add(new SliderSetting("StartDelay", 200.0, 0.0, 500.0, 1.0, () -> this.page.is(PacketMine.Page.General)));
    private final SliderSetting damage = this.add(new SliderSetting("Damage", 0.7F, 0.0, 2.0, 0.01, () -> this.page.is(PacketMine.Page.General)));
    private final SliderSetting maxBreak = this.add(new SliderSetting("MaxBreak", 3.0, 0.0, 20.0, 1.0, () -> this.page.is(PacketMine.Page.General)));
    public final BooleanSetting noGhostHand = this.add(new BooleanSetting("1.21", false, () -> this.page.is(PacketMine.Page.General)));
    public final BooleanSetting noCollide = this.add(new BooleanSetting("NoCollide", true, () -> this.page.is(PacketMine.Page.General)));
    private final EnumSetting<Timing> timing = this.add(new EnumSetting<>("Timing", Timing.All, () -> this.page.getValue() == PacketMine.Page.General));
    private final BooleanSetting grimDisabler = this.add(new BooleanSetting("GrimDisabler", false, () -> this.page.is(PacketMine.Page.General)));
    private final BooleanSetting instant = this.add(new BooleanSetting("Instant", false, () -> this.page.is(PacketMine.Page.General)));
    private final BooleanSetting wait = this.add(new BooleanSetting("Wait", true, () -> !this.instant.getValue() && this.page.is(PacketMine.Page.General)));
    private final BooleanSetting mineAir = this.add(
        new BooleanSetting("MineAir", true, () -> this.wait.getValue() && !this.instant.getValue() && this.page.is(PacketMine.Page.General))
    );
    private final BooleanSetting hotBar = this.add(new BooleanSetting("HotbarSwap", false, () -> this.page.is(PacketMine.Page.General)));
    private final BooleanSetting doubleBreak = this.add(new BooleanSetting("DoubleBreak", true, () -> this.page.is(PacketMine.Page.General))).setParent();
    public final BooleanSetting autoSwitch = this.add(
        new BooleanSetting("AutoSwitch", true, () -> this.page.is(PacketMine.Page.General) && this.doubleBreak.isOpen())
    );
    /**
     * 静默换稿：换工具只发 {@code UpdateSelectedSlotC2SPacket}（服务端知道、客户端界面不动）。
     *
     * <p>原来这项叫 {@code SilentTest} 且默认关 —— 也就是默认走
     * {@code InventoryUtil.switchToSlot}，客户端的选中槽真的会跳一下，
     * 双挖时肉眼就能看到"切了一下稿子"（业主反馈）。现在默认开，改名也把语义写清楚。
     *
     * <p>为什么静默在这里是安全的：挖掘速度用的是 {@code getBreakTime(pos, slot, ...)}
     * 里显式传进去的那个槽位，跟客户端当前选中槽无关；
     * 破坏动画也走 PacketMine 自己的渲染，不依赖手上拿着什么。
     */
    public final BooleanSetting silentSwap = this.add(
        new BooleanSetting("SilentSwap", true, () -> this.page.is(PacketMine.Page.General) && this.doubleBreak.isOpen() && this.autoSwitch.getValue()).setChinese("静默换稿")
    );
    private final SliderSetting start = this.add(
        new SliderSetting("Start", 0.9F, 0.0, 2.0, 0.01, () -> this.page.is(PacketMine.Page.General) && this.doubleBreak.isOpen())
    );
    private final SliderSetting timeOut = this.add(
        new SliderSetting("TimeOut", 1.2F, 0.0, 2.0, 0.01, () -> this.page.is(PacketMine.Page.General) && this.doubleBreak.isOpen())
    );
    private final BooleanSetting setAir = this.add(new BooleanSetting("SetAir", false, () -> this.page.is(PacketMine.Page.General)));
    private final BooleanSetting swing = this.add(new BooleanSetting("Swing", true, () -> this.page.is(PacketMine.Page.General)));
    private final BooleanSetting endSwing = this.add(new BooleanSetting("EndSwing", false, () -> this.page.is(PacketMine.Page.General)));
    public final SliderSetting range = this.add(new SliderSetting("Range", 6.0, 3.0, 10.0, 0.1, () -> this.page.is(PacketMine.Page.General)));
    private final EnumSetting<SwingSide> swingMode = this.add(new EnumSetting<>("SwingSide", SwingSide.All, () -> this.page.is(PacketMine.Page.General)));
    private final BooleanSetting ignoreOcclusion = this.add(new BooleanSetting("IgnoreOcclusion", false, () -> this.page.is(PacketMine.Page.General)));
    private final BooleanSetting unbreakableCancel = this.add(new BooleanSetting("UnbreakableCancel", true, () -> this.page.is(PacketMine.Page.Check)));
    private final BooleanSetting switchReset = this.add(new BooleanSetting("SwitchReset", false, () -> this.page.is(PacketMine.Page.Check)));
    private final BooleanSetting preferWeb = this.add(new BooleanSetting("PreferWeb", true, () -> this.page.is(PacketMine.Page.Check)));
    private final BooleanSetting preferHead = this.add(new BooleanSetting("PreferHead", true, () -> this.page.is(PacketMine.Page.Check)));
    private final BooleanSetting farCancel = this.add(new BooleanSetting("FarCancel", false, () -> this.page.is(PacketMine.Page.Check)));
    private final BooleanSetting onlyGround = this.add(new BooleanSetting("OnlyGround", true, () -> this.page.is(PacketMine.Page.Check)));
    private final BooleanSetting checkWeb = this.add(new BooleanSetting("CheckWeb", true, () -> this.page.is(PacketMine.Page.Check)));
    private final BooleanSetting checkGround = this.add(new BooleanSetting("CheckGround", true, () -> this.page.is(PacketMine.Page.Check)));
    private final BooleanSetting smart = this.add(new BooleanSetting("Smart", true, () -> this.page.is(PacketMine.Page.Check) && this.checkGround.getValue()));
    private final BooleanSetting usingPause = this.add(new BooleanSetting("UsingPause", false, () -> this.page.is(PacketMine.Page.Check)).setParent());
    private final BooleanSetting allowOffhand = this.add(
        new BooleanSetting("AllowOffhand", true, () -> this.page.is(PacketMine.Page.Check) && this.usingPause.isOpen())
    );
    private final BooleanSetting bypassGround = this.add(new BooleanSetting("BypassGround", true, () -> this.page.is(PacketMine.Page.Check)));
    private final SliderSetting bypassTime = this.add(
        new SliderSetting("BypassTime", 400, 0, 2000, () -> this.bypassGround.getValue() && this.page.is(PacketMine.Page.Check))
    );
    private final BindSetting pause = this.add(new BindSetting("Pause", -1, () -> this.page.is(PacketMine.Page.Check)));
    private final BooleanSetting rotate = this.add(new BooleanSetting("StartRotate", true, () -> this.page.is(PacketMine.Page.Rotation)));
    private final BooleanSetting endRotate = this.add(new BooleanSetting("EndRotate", false, () -> this.page.is(PacketMine.Page.Rotation)));
    private final SliderSetting syncTime = this.add(new SliderSetting("Sync", 300, 0, 1000, () -> this.page.is(PacketMine.Page.Rotation)));
    private final BooleanSetting yawStep = this.add(new BooleanSetting("YawStep", false, () -> this.page.is(PacketMine.Page.Rotation)).setParent());
    private final BooleanSetting whenElytra = this.add(
        new BooleanSetting("FallFlying", true, () -> this.page.is(PacketMine.Page.Rotation) && this.yawStep.isOpen())
    );
    private final SliderSetting steps = this.add(
        new SliderSetting("Steps", 0.05, 0.0, 1.0, 0.01, () -> this.page.is(PacketMine.Page.Rotation) && this.yawStep.isOpen())
    );
    private final BooleanSetting checkFov = this.add(
        new BooleanSetting("OnlyLooking", true, () -> this.page.is(PacketMine.Page.Rotation) && this.yawStep.isOpen())
    );
    private final SliderSetting fov = this.add(
        new SliderSetting("Fov", 20.0, 0.0, 360.0, 0.1, () -> this.page.is(PacketMine.Page.Rotation) && this.yawStep.isOpen())
    );
    private final SliderSetting priority = this.add(
        new SliderSetting("Priority", 10, 0, 100, () -> this.page.is(PacketMine.Page.Rotation) && this.yawStep.isOpen())
    );
    public final BooleanSetting crystal = this.add(new BooleanSetting("Crystal", false, () -> this.page.is(PacketMine.Page.Place)).setParent());
    private final BooleanSetting onlyHeadBomber = this.add(
        new BooleanSetting("OnlyCev", true, () -> this.page.is(PacketMine.Page.Place) && this.crystal.isOpen())
    );
    private final BooleanSetting waitPlace = this.add(new BooleanSetting("WaitPlace", true, () -> this.page.is(PacketMine.Page.Place) && this.crystal.isOpen()));
    private final BooleanSetting spamPlace = this.add(
        new BooleanSetting("SpamPlace", false, () -> this.page.is(PacketMine.Page.Place) && this.crystal.isOpen())
    );
    private final BooleanSetting afterBreak = this.add(
        new BooleanSetting("AfterBreak", true, () -> this.page.is(PacketMine.Page.Place) && this.crystal.isOpen())
    );
    private final BooleanSetting checkDamage = this.add(
        new BooleanSetting("DetectProgress", true, () -> this.page.is(PacketMine.Page.Place) && this.crystal.isOpen())
    );
    private final SliderSetting crystalDamage = this.add(
        new SliderSetting("Progress", 0.9F, 0.0, 1.0, 0.01, () -> this.page.is(PacketMine.Page.Place) && this.crystal.isOpen() && this.checkDamage.getValue())
    );
    public final BindSetting obsidian = this.add(new BindSetting("Obsidian", -1, () -> this.page.is(PacketMine.Page.Place)));
    private final BindSetting enderChest = this.add(new BindSetting("EnderChest", -1, () -> this.page.is(PacketMine.Page.Place)));
    private final BooleanSetting placeRotate = this.add(new BooleanSetting("PlaceRotate", true, () -> this.page.is(PacketMine.Page.Place)));
    private final BooleanSetting inventory = this.add(new BooleanSetting("InventorySwap", true, () -> this.page.is(PacketMine.Page.Place)));
    private final SliderSetting placeDelay = this.add(new SliderSetting("PlaceDelay", 100, 0, 1000, () -> this.page.is(PacketMine.Page.Place)));
    private final EnumSetting<PacketMine.ToolSwitchMode> toolSwitchMode = this.add(
        new EnumSetting<>("ToolSwitch", PacketMine.ToolSwitchMode.None, () -> this.page.is(PacketMine.Page.General) && !this.autoSwitch.getValue())
    );
    private final SliderSetting switchDamage = this.add(
        new SliderSetting(
            "SwitchDamage",
            0.5,
            0.0,
            1.0,
            0.01,
            () -> this.page.is(PacketMine.Page.General) && this.toolSwitchMode.getValue() != PacketMine.ToolSwitchMode.None
        )
    );
    private final BooleanSetting fastBypass = this.add(new BooleanSetting("FastBypass", false, () -> this.page.is(PacketMine.Page.General)));
    private final SliderSetting packetDelay = this.add(
        new SliderSetting("PacketDelay", 10.0, 0.0, 100.0, 1.0, () -> this.page.is(PacketMine.Page.General) && this.fastBypass.getValue())
    );
    private final BooleanSetting delayedReset = this.add(new BooleanSetting("DelayedReset", false, () -> this.page.is(PacketMine.Page.Rotation)));
    private final SliderSetting resetDelay = this.add(
        new SliderSetting("ResetDelay", 50, 0, 500, () -> this.page.is(PacketMine.Page.Rotation) && this.delayedReset.getValue())
    );
    private final BooleanSetting checkDouble = this.add(new BooleanSetting("CheckDouble", false, () -> this.page.is(PacketMine.Page.Render)));
    private final EnumSetting<PacketMine.Animation> animation = this.add(
        new EnumSetting<>("Animation", PacketMine.Animation.Up, () -> this.page.is(PacketMine.Page.Render))
    );
    private final EnumSetting<Easing> ease = this.add(new EnumSetting<>("Ease", Easing.CubicInOut, () -> this.page.is(PacketMine.Page.Render)));
    private final EnumSetting<Easing> fadeEase = this.add(new EnumSetting<>("FadeEase", Easing.CubicInOut, () -> this.page.is(PacketMine.Page.Render)));
    private final SliderSetting expandLine = this.add(new SliderSetting("ExpandLine", 0.0, 0.0, 1.0, () -> this.page.is(PacketMine.Page.Render)));
    private final ColorSetting startColor = this.add(new ColorSetting("StartFill", new Color(255, 255, 255, 100), () -> this.page.is(PacketMine.Page.Render)));
    private final ColorSetting startOutlineColor = this.add(
        new ColorSetting("StartOutline", new Color(255, 255, 255, 100), () -> this.page.is(PacketMine.Page.Render))
    );
    private final ColorSetting endColor = this.add(new ColorSetting("EndFill", new Color(255, 255, 255, 100), () -> this.page.is(PacketMine.Page.Render)));
    private final ColorSetting endOutlineColor = this.add(
        new ColorSetting("EndOutline", new Color(255, 255, 255, 100), () -> this.page.is(PacketMine.Page.Render))
    );
    private final ColorSetting doubleColor = this.add(
        new ColorSetting("DoubleFill", new Color(88, 94, 255, 100), () -> this.doubleBreak.getValue() && this.page.is(PacketMine.Page.Render))
    );
    private final ColorSetting doubleOutlineColor = this.add(
        new ColorSetting("DoubleOutline", new Color(88, 94, 255, 100), () -> this.doubleBreak.getValue() && this.page.is(PacketMine.Page.Render))
    );
    private final BooleanSetting text = this.add(new BooleanSetting("Text", true, () -> this.page.is(PacketMine.Page.Render)));
    private final BooleanSetting box = this.add(new BooleanSetting("Box", true, () -> this.page.is(PacketMine.Page.Render)));
    private final BooleanSetting outline = this.add(new BooleanSetting("Outline", true, () -> this.page.is(PacketMine.Page.Render)));
    private final Timer mineTimer = new Timer();
    private final Timer sync = new Timer();
    private final Timer secondTimer = new Timer();
    private final Timer delayTimer = new Timer();
    private final Timer placeTimer = new Timer();
    private final Timer startTime = new Timer();
    public static boolean ghost = false;
    public static boolean complete = false;
    int lastSlot = -1;
    Vec3d directionVec = null;
    Runnable switchBack;
    private long miningAttempt;
    private final PacketMineConfirmation<BlockPos> confirmation = new PacketMineConfirmation<>();
    BlockPos breakPos;
    boolean startPacket = false;
    int breakNumber = 0;
    double breakFinalTime;
    double secondFinalTime;
    boolean sendGroundPacket = false;
    boolean swapped = false;
    int mainSlot = 0;
    private boolean toolSwitched = false;
    private int originalSlot = -1;
    private int bestToolSlot = -1;
    private boolean secondToolSwitched = false;
    private int secondOriginalSlot = -1;
    private int secondBestToolSlot = -1;
    private boolean usingPauseDelayed = false;
    private boolean secondUsingPauseDelayed = false;
    /** 上一个 tick 是否处于"吃东西/喝药造成的暂停"（用来抓暂停结束的那一瞬） */
    private boolean pausedByUsing = false;
    private final Timer packetTimer = new Timer();
    private boolean isRotating = false;
    private Vec3d lastRotationTarget = null;
    private final Timer rotationResetTimer = new Timer();

    public PacketMine() {
        super("PacketMine", Module.Category.Player);
        this.setChinese("发包挖掘");
        INSTANCE = this;
    }

    public static BlockPos getBreakPos() {
        return INSTANCE.isOn() ? INSTANCE.breakPos : null;
    }

    public static void setBreakPos(BlockPos pos) {
        if (INSTANCE.isOn()) {
            INSTANCE.invalidateMiningAttempt();
            INSTANCE.switchBackToOriginal(false);
            INSTANCE.switchBackToOriginal(true);
            INSTANCE.breakPos = pos == null ? null : pos.toImmutable();
        }
    }

    @Override
    public String getInfo() {
        return progress >= 1.0 ? "Done" : this.df.format(progress * 100.0) + "%";
    }

    private void invalidateMiningAttempt() {
        this.miningAttempt++;
        Runnable pending = this.switchBack;
        this.switchBack = null;
        // 失效任务只执行原有换槽回滚，且在新目标换槽前完成。
        if (pending != null && !nullCheck()) pending.run();
    }

    private void resetMining() {
        this.invalidateMiningAttempt();
        this.confirmation.reset();
        this.switchBackToOriginal(false);
        this.switchBackToOriginal(true);
        this.startPacket = false;
        ghost = false;
        complete = false;
        this.breakPos = null;
        secondPos = null;
        this.toolSwitched = false;
        this.secondToolSwitched = false;
        this.usingPauseDelayed = false;
        this.secondUsingPauseDelayed = false;
        this.isRotating = false;
        this.lastRotationTarget = null;
        this.pausedByUsing = false;
    }

    /**
     * PacketMine 当前是否处于「静默工具切换」状态。
     *
     * <p>含义：服务端认为你手上是工具，而客户端 $selectedSlot$ 没变（见 {@link #switchBackToOriginal}
     * 的 Silent 分支）。**其它模块在做自己的静默换槽之前必须先查这个** ——
     * 两边同时改服务端的持有槽会互相覆盖，表现就是「方块放不出去 / 水晶放不出来」。
     *
     * <p>⚠️ 这是补 {@code AutoCrystalPlus} 的一个历史窟窿：那边原来用反射读
     * {@code PacketMine.silentSlot}，而**该字段从来不存在**，反射恒抛、被 catch 吞掉，
     * 于是「静默挖矿时不抢槽」的保护一直处于失效状态（问题 D1）。
     */
    public boolean isSilentSwitching() {
        return this.toolSwitchMode.getValue() == PacketMine.ToolSwitchMode.Silent
            && (this.toolSwitched || this.secondToolSwitched);
    }

    private void switchBackToOriginal(boolean isSecond) {
        if (this.toolSwitchMode.getValue() != PacketMine.ToolSwitchMode.None) {
            boolean wasSwitched = isSecond ? this.secondToolSwitched : this.toolSwitched;
            if (wasSwitched) {
                int original = isSecond ? this.secondOriginalSlot : this.originalSlot;
                // 发还原槽包前释放标记，SwitchReset 的同步回调再次重置时不会递归。
                if (isSecond) this.secondToolSwitched = false;
                else this.toolSwitched = false;
                if (original >= 0 && original <= 8) {
                    switch ((PacketMine.ToolSwitchMode)this.toolSwitchMode.getValue()) {
                        case Delay:
                            InventoryUtil.switchToSlot(original);
                            break;
                        case Silent:
                            mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(original));
                    }

                    if (!isSecond) {
                        this.toolSwitched = false;
                    } else {
                        this.secondToolSwitched = false;
                    }
                } else {
                    if (!isSecond) {
                        this.toolSwitched = false;
                    } else {
                        this.secondToolSwitched = false;
                    }
                }
            }
        }
    }

    private void handleToolSwitching(boolean isSecond) {
        if (this.toolSwitchMode.getValue() != PacketMine.ToolSwitchMode.None) {
            BlockPos targetPos = isSecond ? secondPos : this.breakPos;
            if (targetPos == null) {
                this.switchBackToOriginal(isSecond);
            } else if (!this.isAir(targetPos) && !unbreakable(targetPos)) {
                if (MathHelper.sqrt((float)mc.player.getEyePos().squaredDistanceTo(targetPos.toCenterPos())) > this.range.getValue() + 1.0) {
                    this.switchBackToOriginal(isSecond);
                } else {
                    if (this.startPacket) {
                        boolean wasSwitched = isSecond ? this.secondToolSwitched : this.toolSwitched;
                        if (wasSwitched) {
                            return;
                        }

                        boolean isPausing = this.usingPause.getValue()
                            && mc.player.isUsingItem()
                            && (!this.allowOffhand.getValue() || mc.player.getActiveHand() != Hand.MAIN_HAND);
                        if (isPausing) {
                            if (isSecond) {
                                this.secondUsingPauseDelayed = true;
                            } else {
                                this.usingPauseDelayed = true;
                            }

                            return;
                        }

                        this.performToolSwitch(isSecond);
                    }
                }
            } else {
                this.switchBackToOriginal(isSecond);
            }
        }
    }

    private void performToolSwitch(boolean isSecond) {
        BlockPos targetPos = isSecond ? secondPos : this.breakPos;
        int bestSlot = this.getTool(targetPos);
        if (bestSlot != -1 && bestSlot != mc.player.getInventory().selectedSlot) {
            double finalTime = isSecond ? this.secondFinalTime : this.breakFinalTime;
            if (!(finalTime <= 0.0)) {
                Timer progressTimer = isSecond ? this.secondTimer : this.mineTimer;
                double currentProgress = Math.min(progressTimer.getMs() / finalTime, 1.0);
                double threshold = Math.min(this.switchDamage.getValue(), 1.0);
                if (currentProgress >= threshold) {
                    if (isSecond) {
                        this.secondOriginalSlot = mc.player.getInventory().selectedSlot;
                        this.secondBestToolSlot = bestSlot;
                    } else {
                        this.originalSlot = mc.player.getInventory().selectedSlot;
                        this.bestToolSlot = bestSlot;
                    }

                    switch ((PacketMine.ToolSwitchMode)this.toolSwitchMode.getValue()) {
                        case Delay:
                            InventoryUtil.switchToSlot(bestSlot);
                            break;
                        case Silent:
                            mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(bestSlot));
                    }

                    if (!isSecond) {
                        this.toolSwitched = true;
                    } else {
                        this.secondToolSwitched = true;
                    }
                }
            }
        }
    }

    private void sendFastBypassPackets() {
        if (this.fastBypass.getValue() && this.packetTimer.passedMs((long)this.packetDelay.getValue())) {
            BlockPos highPos = new BlockPos(this.breakPos.getX(), 400, this.breakPos.getZ());

            for (int i = 0; i < 3; i++) {
                int heightOffset = i * 10;
                Direction randomDir = Direction.values()[(int)(Math.random() * Direction.values().length)];
                sendSequencedPacket(id -> new PlayerActionC2SPacket(Action.START_DESTROY_BLOCK, highPos.up(heightOffset), randomDir, id));
            }

            this.packetTimer.reset();
        }
    }

    private void scheduleRotationReset() {
        if (!this.delayedReset.getValue()) {
            tcp.ROTATION.snapBack();
        } else {
            this.isRotating = true;
            this.rotationResetTimer.reset();
            new Thread(() -> {
                try {
                    Thread.sleep(this.resetDelay.getValueInt());
                } catch (InterruptedException interruptedException) {
                }

                if (this.isRotating && this.rotationResetTimer.passedMs(this.resetDelay.getValue())) {
                    tcp.ROTATION.snapBack();
                    this.isRotating = false;
                }
            }).start();
        }
    }

    @EventListener
    public void onRotate(RotationEvent event) {
        if (this.rotate.getValue() && this.shouldYawStep() && this.directionVec != null && !this.sync.passedMs(this.syncTime.getValue())) {
            event.setTarget(this.directionVec, this.steps.getValueFloat(), this.priority.getValueFloat());
        }
    }

    @Override
    public void onLogin() {
        this.resetMining();
    }

    @Override
    public void onDisable() {
        this.resetMining();
    }

    /** 当前是否因为"正在吃东西/喝药"被 usingPause 挡住（此时不换稿，也不该继续推进挖掘） */
    private boolean pausedByUsing() {
        return this.usingPause.getValue()
                && mc.player != null
                && mc.player.isUsingItem()
                && (!this.allowOffhand.getValue() || mc.player.getActiveHand() != Hand.MAIN_HAND);
    }

    /**
     * 暂停结束后的对齐：进度归零 + 重发 START。
     *
     * <p>暂停期间服务端那侧的挖掘进度既没推进、还会自行衰减，
     * 而客户端的进度表一直在跑 —— 两边必须重新对齐，否则就是"显示挖完了其实没挖"。
     * 宁可慢半个循环，也不要假进度。
     */
    private void restartBreaksAfterPause() {
        if (mc.player == null || mc.world == null) {
            return;
        }
        this.invalidateMiningAttempt();
        this.mineTimer.reset();
        this.startTime.reset();
        this.secondTimer.reset();
        this.secondAnim.reset();
        this.switchBackToOriginal(false);
        this.switchBackToOriginal(true);
        PacketMineRecovery.resume(
            this.breakPos != null && !this.isAir(this.breakPos) ? this.breakPos.toImmutable() : null,
            secondPos != null && !this.isAir(secondPos) ? secondPos.toImmutable() : null,
            this::resendAction
        );
    }

    /** 恢复原有双挖协议：副 START/STOP，再主 START。 */
    private void resendAction(BlockPos pos, PacketMineRecovery.Action action) {
        if (pos == null || this.isAir(pos)) {
            return;
        }
        Direction side = BlockUtil.getClickSide(pos);
        if (side == null) {
            side = Direction.UP;
        }
        Direction finalSide = side;
        Action packetAction = action == PacketMineRecovery.Action.START ? Action.START_DESTROY_BLOCK : Action.STOP_DESTROY_BLOCK;
        sendSequencedPacket(id -> new PlayerActionC2SPacket(packetAction, pos, finalSide, id));
    }

    private void autoSwitch() {
        if (this.autoSwitch.getValue() && this.doubleBreak.getValue() && this.toolSwitchMode.getValue() == PacketMine.ToolSwitchMode.None) {
            int index = -1;
            if (secondPos != null) {
                float CurrentFastest = 1.0F;

                for (int i = 0; i < 9; i++) {
                    ItemStack stack = mc.player.getInventory().getStack(i);
                    if (stack != ItemStack.EMPTY) {
                        float digSpeed = EnchantmentHelper.getLevel(
                            mc.world
                                .getRegistryManager()
                                .getWrapperOrThrow(Enchantments.EFFICIENCY.getRegistryRef())
                                .getOptional(Enchantments.EFFICIENCY)
                                .get(),
                            stack
                        );
                        float destroySpeed = stack.getMiningSpeedMultiplier(mc.world.getBlockState(secondPos));
                        if (digSpeed + destroySpeed > CurrentFastest) {
                            CurrentFastest = digSpeed + destroySpeed;
                            index = i;
                        }
                    }
                }
            }

            if (index != -1
                && !mc.options.useKey.isPressed()
                && !mc.options.attackKey.isPressed()
                && !mc.player.isUsingItem()
                && this.secondTimer.passedMs(this.getBreakTime(secondPos, index, this.start.getValue()))) {
                if (index != mc.player.getInventory().selectedSlot) {
                    this.mainSlot = mc.player.getInventory().selectedSlot;
                    if (this.silentSwap.getValue()) {
                        mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(index));
                    } else {
                        InventoryUtil.switchToSlot(index);
                    }

                    this.swapped = true;
                }
            } else if (this.swapped) {
                if (this.silentSwap.getValue()) {
                    mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(this.mainSlot));
                } else {
                    InventoryUtil.switchToSlot(this.mainSlot);
                }

                this.swapped = false;
            }
        }
    }

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (!nullCheck()) {
            this.confirmation.track(this.breakPos, secondPos);
            complete = this.confirmation.primaryAir();

            if (secondPos != null) {
                int secondSlot = this.getTool(secondPos);
                if (secondSlot == -1) {
                    secondSlot = mc.player.getInventory().selectedSlot;
                }

                if (!this.isAir(secondPos)) {
                    this.secondFinalTime = this.getBreakTime(secondPos, secondSlot, 1.0);
                }
                if (!this.confirmation.secondaryAir() && !unbreakable(secondPos)) {
                    double time = this.isAir(secondPos) ? this.secondFinalTime : this.getBreakTime(secondPos, mc.player.getInventory().selectedSlot, 1.0);
                    if (!this.pausedByUsing && !this.pausedByUsing() && this.secondTimer.passedMs(time * this.timeOut.getValue())) {
                        this.switchBackToOriginal(true);
                        secondPos = null;
                    }
                } else {
                    this.switchBackToOriginal(true);
                    secondPos = null;
                }
            }

            // 暂停（吃东西/喝药）结束的那一瞬：把进行中的挖掘全部重启。
            // 暂停期间换稿被挡住，第二次挖掘是用"手上原来那件东西"发的 START 包 ——
            // 服务端根本没挖动，客户端却按有稿子的速度把进度条跑满，
            // 就是业主说的「双挖时吃苹果，吃完进度条走满却只挖掉一个」。
            boolean pausedNow = this.pausedByUsing();
            if (this.pausedByUsing && !pausedNow) {
                this.restartBreaksAfterPause();
            }
            this.pausedByUsing = pausedNow;

            if (this.usingPauseDelayed && (!mc.player.isUsingItem() || this.allowOffhand.getValue() && mc.player.getActiveHand() != Hand.MAIN_HAND)) {
                this.usingPauseDelayed = false;
                this.performToolSwitch(false);
            }

            if (this.secondUsingPauseDelayed && (!mc.player.isUsingItem() || this.allowOffhand.getValue() && mc.player.getActiveHand() != Hand.MAIN_HAND)) {
                this.secondUsingPauseDelayed = false;
                this.performToolSwitch(true);
            }

            this.handleToolSwitching(false);
            this.handleToolSwitching(true);
            if (this.switchBack != null && event.isPre()) {
                Runnable pending = this.switchBack;
                this.switchBack = null;
                pending.run();
            }

            if ((!this.timing.is(Timing.Pre) || !event.isPost()) && (!this.timing.is(Timing.Post) || !event.isPre())) {
                if (mc.player.isDead()) {
                    secondPos = null;
                }

                this.autoSwitch();
                if (mc.player.isCreative()) {
                    this.resetMining();
                } else if (this.breakPos == null) {
                    this.resetMining();
                } else {
                    int slot = this.getTool(this.breakPos);
                    if (slot == -1) {
                        slot = mc.player.getInventory().selectedSlot;
                    }

                    this.breakFinalTime = this.getBreakTime(this.breakPos, slot);
                    progress = this.mineTimer.getMs() / this.breakFinalTime;
                    if (this.isAir(this.breakPos)) {
                        this.breakNumber = 0;
                    }

                    if ((!(this.breakNumber > this.maxBreak.getValue() - 1.0) || !(this.maxBreak.getValue() > 0.0) || complete)
                        && (this.wait.getValue() || !this.isAir(this.breakPos) || this.instant.getValue())) {
                        if (unbreakable(this.breakPos)) {
                            if (this.unbreakableCancel.getValue()) {
                                this.resetMining();
                            }

                            this.breakNumber = 0;
                        } else if (MathHelper.sqrt((float)mc.player.getEyePos().squaredDistanceTo(this.breakPos.toCenterPos())) > this.range.getValue()) {
                            if (this.farCancel.getValue()) {
                                this.resetMining();
                            }
                        } else if ((
                                !this.usingPause.getValue()
                                    || !mc.player.isUsingItem()
                                    || this.allowOffhand.getValue() && mc.player.getActiveHand() != Hand.MAIN_HAND
                            )
                            && !this.pause.isPressed()
                            && (!Blink.INSTANCE.isOn() || !Blink.INSTANCE.pauseModule.getValue())
                            && (!this.breakPos.equals(AutoAnchor.INSTANCE.currentPos) || !(BlockUtil.getBlock(getBreakPos()) instanceof RespawnAnchorBlock))
                            && (this.hotBar.getValue() || EntityUtil.inInventory())) {
                            if (!this.isAir(this.breakPos)) {
                                if (this.canPlaceCrystal(this.breakPos.up()) && this.shouldCrystal()) {
                                    if (this.placeTimer.passedMs(this.placeDelay.getValue())) {
                                        if (this.checkDamage.getValue()) {
                                            if (this.mineTimer.getMs() / this.breakFinalTime >= this.crystalDamage.getValue() && !this.placeCrystal()) {
                                                return;
                                            }
                                        } else if (!this.placeCrystal()) {
                                            return;
                                        }
                                    } else if (this.startPacket) {
                                        return;
                                    }
                                }
                            } else {
                                if (this.shouldCrystal()) {
                                    for (Direction facing : Direction.values()) {
                                        CombatUtil.attackCrystal(this.breakPos.offset(facing), this.placeRotate.getValue(), true);
                                    }
                                }

                                if (this.placeTimer.passedMs(this.placeDelay.getValue()) && BlockUtil.canPlace(this.breakPos) && mc.currentScreen == null) {
                                    if (this.enderChest.isPressed()) {
                                        int eChest = this.findBlock(Blocks.ENDER_CHEST);
                                        if (eChest != -1) {
                                            int oldSlot = mc.player.getInventory().selectedSlot;
                                            this.doSwap(eChest, eChest);
                                            BlockUtil.placeBlock(this.breakPos, this.placeRotate.getValue(), true);
                                            this.doSwap(oldSlot, eChest);
                                            this.placeTimer.reset();
                                        }
                                    } else if (this.obsidian.isPressed()) {
                                        int obsidian = this.findBlock(Blocks.OBSIDIAN);
                                        if (obsidian != -1) {
                                            boolean hasCrystal = false;
                                            if (this.shouldCrystal()) {
                                                for (Entity entity : BlockUtil.getEntities(new Box(this.breakPos.up()))) {
                                                    if (entity instanceof EndCrystalEntity) {
                                                        hasCrystal = true;
                                                        break;
                                                    }
                                                }
                                            }

                                            if (!hasCrystal || this.spamPlace.getValue()) {
                                                int oldSlot = mc.player.getInventory().selectedSlot;
                                                this.doSwap(obsidian, obsidian);
                                                BlockUtil.placeBlock(this.breakPos, this.placeRotate.getValue(), true);
                                                this.doSwap(oldSlot, obsidian);
                                                this.placeTimer.reset();
                                            }
                                        }
                                    }
                                }

                                this.breakNumber = 0;
                            }

                            if (this.waitPlace.getValue()) {
                                for (Direction i : Direction.values()) {
                                    if (this.breakPos.offset(i).equals(AutoCrystal.INSTANCE.crystalPos)) {
                                        if (AutoCrystal.INSTANCE.canPlaceCrystal(this.breakPos, false, false)) {
                                            return;
                                        }
                                        break;
                                    }
                                }
                            }

                            if (this.delayTimer.passed((long)this.stopDelay.getValue())) {
                                if (this.startPacket) {
                                    if (this.isAir(this.breakPos)) {
                                        return;
                                    }

                                    if (this.onlyGround.getValue() && !mc.player.isOnGround()) {
                                        return;
                                    }

                                    if (this.mineTimer.passed((long)this.breakFinalTime)) {
                                        Direction side = BlockUtil.getClickSide(this.breakPos);
                                        if (this.ignoreOcclusion.getValue() && side == null) {
                                            side = Direction.UP;
                                        }

                                        Direction finalSide = side;
                                        if (this.endRotate.getValue()
                                            && this.shouldYawStep()
                                            && !this.faceVector(this.breakPos.toCenterPos().offset(finalSide, 0.5))) {
                                            return;
                                        }

                                        int old = mc.player.getInventory().selectedSlot;
                                        boolean shouldSwitch;
                                        if (this.hotBar.getValue()) {
                                            shouldSwitch = slot != old;
                                        } else {
                                            if (slot < 9) {
                                                slot += 36;
                                            }

                                            shouldSwitch = old + 36 != slot;
                                        }

                                        if (shouldSwitch) {
                                            if (this.hotBar.getValue()) {
                                                InventoryUtil.switchToSlot(slot);
                                            } else {
                                                mc.interactionManager
                                                    .clickSlot(mc.player.currentScreenHandler.syncId, slot, old, SlotActionType.SWAP, mc.player);
                                            }
                                        }

                                        int finalSlot = slot;
                                        BlockPos finishingPos = this.breakPos.toImmutable();
                                        long finishingAttempt = this.miningAttempt;
                                        this.switchBack = () -> {
                                            if (PacketMineRecovery.canFinish(finishingPos, this.breakPos, finishingAttempt, this.miningAttempt, this.pausedByUsing())
                                                && (!this.endRotate.getValue() || this.faceVector(finishingPos.toCenterPos().offset(finalSide, 0.5)))) {
                                                sendSequencedPacket(id -> new PlayerActionC2SPacket(Action.STOP_DESTROY_BLOCK, finishingPos, finalSide, id));
                                                if (this.endSwing.getValue()) {
                                                    EntityUtil.swingHand(Hand.MAIN_HAND, this.swingMode.getValue());
                                                }

                                                if (shouldSwitch) {
                                                    if (this.hotBar.getValue()) {
                                                        InventoryUtil.switchToSlot(old);
                                                    } else {
                                                        mc.interactionManager
                                                            .clickSlot(mc.player.currentScreenHandler.syncId, finalSlot, old, SlotActionType.SWAP, mc.player);
                                                    }
                                                }

                                                this.breakNumber++;
                                                this.delayTimer.reset();
                                                this.startTime.reset();
                                                if (this.afterBreak.getValue() && this.shouldCrystal()) {
                                                    for (Direction facing : Direction.values()) {
                                                        CombatUtil.attackCrystal(finishingPos.offset(facing), this.placeRotate.getValue(), true);
                                                    }
                                                }

                                                if (this.setAir.getValue()) {
                                                    mc.world.setBlockState(finishingPos, Blocks.AIR.getDefaultState());
                                                }

                                                if (this.endRotate.getValue() && !this.shouldYawStep()) {
                                                    this.scheduleRotationReset();
                                                }

                                                ghost = true;
                                            } else if (shouldSwitch) {
                                                if (this.hotBar.getValue()) {
                                                    InventoryUtil.switchToSlot(old);
                                                } else {
                                                    mc.interactionManager
                                                        .clickSlot(mc.player.currentScreenHandler.syncId, finalSlot, old, SlotActionType.SWAP, mc.player);
                                                }
                                            }
                                        };
                                        if (!this.noGhostHand.getValue()) {
                                            Runnable pending = this.switchBack;
                                            this.switchBack = null;
                                            pending.run();
                                        }
                                    }
                                } else {
                                    if (!this.startTime.passed(this.startDelay.getValueInt())) {
                                        return;
                                    }

                                    if (!this.mineAir.getValue() && this.isAir(this.breakPos)) {
                                        return;
                                    }

                                    Direction side = BlockUtil.getClickSide(this.breakPos);
                                    if (this.ignoreOcclusion.getValue() && side == null) {
                                        side = Direction.UP;
                                    }

                                    Direction finalSide = side;
                                    if (this.rotate.getValue()) {
                                        Vec3i vec3i = finalSide.getVector();
                                        if (!this.faceVector(
                                            this.breakPos.toCenterPos().add(new Vec3d(vec3i.getX() * 0.5, vec3i.getY() * 0.5, vec3i.getZ() * 0.5))
                                        )) {
                                            return;
                                        }
                                    }

                                    this.mineTimer.reset();
                                    this.animationTime.reset();
                                    if (this.swing.getValue()) {
                                        EntityUtil.swingHand(Hand.MAIN_HAND, this.swingMode.getValue());
                                    }

                                    if (this.doubleBreak.getValue()) {
                                        if (secondPos == null) {
                                            double breakTime = this.getBreakTime(this.breakPos, slot, 1.0);
                                            this.secondAnim.reset();
                                            this.secondAnim.setLength((long)breakTime);
                                            this.secondTimer.reset();
                                            secondPos = this.breakPos;
                                        }

                                        this.doDoubleBreak(finalSide);
                                    }

                                    sendSequencedPacket(id -> new PlayerActionC2SPacket(Action.START_DESTROY_BLOCK, this.breakPos, finalSide, id));
                                    this.sendFastBypassPackets();
                                    if (this.rotate.getValue() && !this.shouldYawStep()) {
                                        this.scheduleRotationReset();
                                    }

                                    this.startTime.reset();
                                }
                            }
                        }
                    } else {
                        if (this.breakPos.equals(secondPos)) {
                            secondPos = null;
                        }

                        this.resetMining();
                    }
                }
            }
        }
    }

    private void breakBlock(BlockPos breakPos) {
        mc.world.getBlockState(breakPos).getBlock().onBreak(mc.world, breakPos, mc.world.getBlockState(breakPos), mc.player);
    }

    void doDoubleBreak(Direction side) {
        sendSequencedPacket(id -> new PlayerActionC2SPacket(Action.START_DESTROY_BLOCK, this.breakPos, side, id));
        sendSequencedPacket(id -> new PlayerActionC2SPacket(Action.STOP_DESTROY_BLOCK, this.breakPos, side, id));
    }

    boolean placeCrystal() {
        int crystal = this.findCrystal();
        if (crystal != -1) {
            int oldSlot = mc.player.getInventory().selectedSlot;
            this.doSwap(crystal, crystal);
            BlockUtil.placeCrystal(this.breakPos.up(), this.placeRotate.getValue());
            this.doSwap(oldSlot, crystal);
            this.placeTimer.reset();
            return !this.waitPlace.getValue();
        } else {
            return true;
        }
    }

    @EventListener
    public void onAttackBlock(ClickBlockEvent event) {
        if (!nullCheck() && !mc.player.isCreative()) {
            event.cancel();
            BlockPos pos = event.getPos();
            if (!pos.equals(this.breakPos)
                && !unbreakable(pos)
                && (this.breakPos == null || !this.preferWeb.getValue() || BlockUtil.getBlock(this.breakPos) != Blocks.COBWEB)
                && (
                    this.breakPos == null
                        || !this.preferHead.getValue()
                        || !mc.player.isCrawling()
                        || !EntityUtil.getPlayerPos(true).up().equals(this.breakPos)
                )
                && (this.ignoreOcclusion.getValue() || BlockUtil.getClickSideStrict(pos) != null)
                && !(MathHelper.sqrt((float)mc.player.getEyePos().squaredDistanceTo(pos.toCenterPos())) > this.range.getValue())) {
                this.invalidateMiningAttempt();
                this.switchBackToOriginal(false);
                this.switchBackToOriginal(true);
                this.breakPos = pos.toImmutable();
                this.breakNumber = 0;
                this.startPacket = false;
                ghost = false;
                complete = false;
                this.mineTimer.reset();
                this.animationTime.reset();
                this.toolSwitched = false;
                this.secondToolSwitched = false;
                this.originalSlot = mc.player.getInventory().selectedSlot;
                this.secondOriginalSlot = -1;
                if (!Blink.INSTANCE.isOn() || !Blink.INSTANCE.pauseModule.getValue()) {
                    Direction side = BlockUtil.getClickSide(this.breakPos);
                    if (this.ignoreOcclusion.getValue() && side == null) {
                        side = Direction.UP;
                    }

                    Direction finalSide = side;
                    if (this.rotate.getValue()) {
                        Vec3i vec3i = finalSide.getVector();
                        if (!this.faceVector(this.breakPos.toCenterPos().add(new Vec3d(vec3i.getX() * 0.5, vec3i.getY() * 0.5, vec3i.getZ() * 0.5)))) {
                            return;
                        }
                    }

                    if (this.startTime.passed(this.startDelay.getValueInt())) {
                        if (this.swing.getValue()) {
                            EntityUtil.swingHand(Hand.MAIN_HAND, this.swingMode.getValue());
                        }

                        if (this.doubleBreak.getValue()) {
                            if (secondPos == null) {
                                int slot = this.getTool(this.breakPos);
                                if (slot == -1) {
                                    slot = mc.player.getInventory().selectedSlot;
                                }

                                this.secondFinalTime = this.getBreakTime(this.breakPos, slot, 1.0);
                                this.secondAnim.reset();
                                this.secondAnim.setLength((long)this.secondFinalTime);
                                this.secondTimer.reset();
                                secondPos = this.breakPos;
                            }

                            this.doDoubleBreak(finalSide);
                        }

                        int slot = this.getTool(this.breakPos);
                        if (slot == -1) {
                            slot = mc.player.getInventory().selectedSlot;
                        }

                        this.breakFinalTime = this.getBreakTime(this.breakPos, slot);
                        sendSequencedPacket(id -> new PlayerActionC2SPacket(Action.START_DESTROY_BLOCK, this.breakPos, finalSide, id));
                        if (this.rotate.getValue() && !this.shouldYawStep()) {
                            this.scheduleRotationReset();
                        }

                        this.startTime.reset();
                    }
                }
            }
        }
    }

    public void mine(BlockPos pos) {
        if (!nullCheck()) {
            if (mc.player.isCreative()) {
                mc.interactionManager.attackBlock(pos, BlockUtil.getClickSide(pos));
            } else if (this.isOff()) {
                mc.interactionManager.attackBlock(pos, BlockUtil.getClickSide(pos));
            } else if (!pos.equals(this.breakPos)
                && !unbreakable(pos)
                && (this.breakPos == null || !this.preferWeb.getValue() || BlockUtil.getBlock(this.breakPos) != Blocks.COBWEB)
                && (
                    this.breakPos == null
                        || !this.preferHead.getValue()
                        || !mc.player.isCrawling()
                        || !EntityUtil.getPlayerPos(true).up().equals(this.breakPos)
                )
                && (this.ignoreOcclusion.getValue() || BlockUtil.getClickSideStrict(pos) != null)
                && !(MathHelper.sqrt((float)mc.player.getEyePos().squaredDistanceTo(pos.toCenterPos())) > this.range.getValue())) {
                this.invalidateMiningAttempt();
                this.switchBackToOriginal(false);
                this.switchBackToOriginal(true);
                this.breakPos = pos.toImmutable();
                this.breakNumber = 0;
                this.startPacket = false;
                ghost = false;
                complete = false;
                this.mineTimer.reset();
                this.animationTime.reset();
                this.toolSwitched = false;
                this.secondToolSwitched = false;
                this.originalSlot = mc.player.getInventory().selectedSlot;
                this.secondOriginalSlot = -1;
            }
        }
    }

    boolean faceVector(Vec3d directionVec) {
        if (!this.shouldYawStep()) {
            // ==== TCPHack 保留的专属升级，不要回退成 lookAt(directionVec) ====
            // Alien 原版这里是直接转头并无条件 return true。TCPHack 改成按优先级认领：
            //   - PacketMine 的 Priority 默认 80，高于自动水晶的 10，挖掘期间准星不会被抢走
            //   - 返回值是真实认领结果：认领失败就不能继续挖，否则 attackBlock 会打在错误方向上
            // 挖掘依赖当前准星，所以这里必须返回真实结果。
            boolean claimed = tcp.ROTATION.claimRotation(directionVec, this.priority.getValueFloat());
            if (claimed) {
                // Alien 新增的状态记录，供 DelayedReset 判断"是否需要延迟复位视角"
                this.isRotating = true;
                this.lastRotationTarget = directionVec;
            }
            return claimed;
        }
        this.sync.reset();
        this.directionVec = directionVec;
        if (tcp.ROTATION.inFov(directionVec, this.fov.getValueFloat())) {
            return true;
        }
        return !this.checkFov.getValue();
    }

    @Override
    public void onRender3D(MatrixStack matrixStack) {
        if (!mc.player.isCreative()) {
            if (secondPos != null) {
                if (!this.checkDouble.getValue() || !secondPos.equals(this.breakPos)) {
                    this.secondAnim.setLength((long)this.secondFinalTime);
                    double ease = this.secondAnim.ease(this.ease.getValue());
                    if (this.box.getValue()) {
                        Render3DUtil.drawFill(matrixStack, this.getFillBox(secondPos, ease), this.doubleColor.getValue());
                    }

                    if (this.outline.getValue()) {
                        Render3DUtil.drawBox(matrixStack, this.getOutlineBox(secondPos, ease), this.doubleOutlineColor.getValue());
                    }
                }
            }

            if (this.breakPos != null) {
                progress = this.mineTimer.getMs() / this.breakFinalTime;
                this.animationTime.setLength((long)this.breakFinalTime);
                double easex = this.animationTime.ease(this.ease.getValue());
                if (unbreakable(this.breakPos)) {
                    if (this.box.getValue()) {
                        Render3DUtil.drawFill(matrixStack, new Box(this.breakPos), this.startColor.getValue());
                    }

                    if (this.outline.getValue()) {
                        Render3DUtil.drawBox(matrixStack, new Box(this.breakPos), this.startOutlineColor.getValue());
                    }

                    return;
                }

                if (this.box.getValue()) {
                    Render3DUtil.drawFill(matrixStack, this.getFillBox(this.breakPos, easex), this.getColor(this.animationTime.ease(this.fadeEase.getValue())));
                }

                if (this.outline.getValue()) {
                    Render3DUtil.drawBox(
                        matrixStack, this.getOutlineBox(this.breakPos, easex), this.getOutlineColor(this.animationTime.ease(this.fadeEase.getValue()))
                    );
                }

                if (this.text.getValue()) {
                    if (this.isAir(this.breakPos)) {
                        Render3DUtil.drawText3D("Waiting", this.breakPos.toCenterPos(), -1);
                    } else if ((int)this.mineTimer.getMs() < this.breakFinalTime) {
                        Render3DUtil.drawText3D(this.df.format(progress * 100.0) + "%", this.breakPos.toCenterPos(), -1);
                    } else {
                        Render3DUtil.drawText3D("100.0%", this.breakPos.toCenterPos(), -1);
                    }
                }
            } else {
                progress = 0.0;
            }
        } else {
            progress = 0.0;
        }
    }

    private Box getFillBox(BlockPos pos, double ease) {
        switch ((PacketMine.Animation)this.animation.getValue()) {
            case Center:
                ease = (1.0 - ease) / 2.0;
                return new Box(pos).shrink(ease, ease, ease).shrink(-ease, -ease, -ease);
            case Grow:
                ease = (1.0 - ease) / 2.0;
                return new Box(pos).shrink(ease, 0.0, ease).shrink(-ease, 0.0, -ease);
            case Up:
                return new Box(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1, pos.getY() + ease, pos.getZ() + 1);
            case Down:
                return new Box(pos.getX(), pos.getY() + 1 - ease, pos.getZ(), pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
            case Oscillation:
                return new Box(pos).shrink(ease, ease, ease).shrink(-ease, -ease, -ease);
            default:
                return new Box(pos);
        }
    }

    private Box getOutlineBox(BlockPos pos, double ease) {
        ease = Math.min(ease + this.expandLine.getValue(), 1.0);
        switch ((PacketMine.Animation)this.animation.getValue()) {
            case Center:
                ease = (1.0 - ease) / 2.0;
                return new Box(pos).shrink(ease, ease, ease).shrink(-ease, -ease, -ease);
            case Grow:
                ease = (1.0 - ease) / 2.0;
                return new Box(pos).shrink(ease, 0.0, ease).shrink(-ease, 0.0, -ease);
            case Up:
                return new Box(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1, pos.getY() + ease, pos.getZ() + 1);
            case Down:
                return new Box(pos.getX(), pos.getY() + 1 - ease, pos.getZ(), pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
            case Oscillation:
                return new Box(pos).shrink(ease, ease, ease).shrink(-ease, -ease, -ease);
            default:
                return new Box(pos);
        }
    }

    @EventListener
    public void onPacketReceive(PacketEvent.Receive event) {
        if (event.isCancelled() || nullCheck()) return;
        if (event.getPacket() instanceof BlockUpdateS2CPacket packet) {
            BlockPos pos = packet.getPos().toImmutable();
            boolean air = packet.getState().isAir();
            mc.execute(() -> this.confirmServerState(pos, air));
        } else if (event.getPacket() instanceof ChunkDeltaUpdateS2CPacket packet) {
            // visitUpdates 的 BlockPos 可复用，复制后才跨线程传递。
            packet.visitUpdates((pos, state) -> {
                BlockPos immutablePos = pos.toImmutable();
                boolean air = state.isAir();
                mc.execute(() -> this.confirmServerState(immutablePos, air));
            });
        }
    }

    private void confirmServerState(BlockPos pos, boolean air) {
        if (this.isOff() || nullCheck()) return;
        this.confirmation.track(this.breakPos, secondPos);
        this.confirmation.update(pos, air);
        complete = this.confirmation.primaryAir();
    }

    @EventListener(priority = -200)
    public void onPacketSend(PacketEvent.Send event) {
        if (!nullCheck() && !mc.player.isCreative()) {
            if (event.getPacket() instanceof PlayerMoveC2SPacket) {
                if (this.bypassGround.getValue()
                    && !mc.player.isFallFlying()
                    && this.breakPos != null
                    && !this.isAir(this.breakPos)
                    && this.bypassTime.getValue() > 0.0
                    && MathHelper.sqrt((float)this.breakPos.toCenterPos().squaredDistanceTo(mc.player.getEyePos())) <= this.range.getValueFloat() + 2.0F) {
                    double breakTime = this.breakFinalTime - this.bypassTime.getValue();
                    if (breakTime <= 0.0 || this.mineTimer.passed((long)breakTime)) {
                        this.sendGroundPacket = true;
                        ((IPlayerMoveC2SPacket)event.getPacket()).setOnGround(true);
                    }
                } else {
                    this.sendGroundPacket = false;
                }
            } else if (event.getPacket() instanceof UpdateSelectedSlotC2SPacket packet) {
                if (packet.getSelectedSlot() != this.lastSlot) {
                    this.lastSlot = packet.getSelectedSlot();
                    if (this.switchReset.getValue()) {
                        this.resetMining();
                    }
                }
            } else if (event.getPacket() instanceof PlayerActionC2SPacket packetx) {
                if (packetx.getAction() == Action.START_DESTROY_BLOCK) {
                    if (this.breakPos == null || !packetx.getPos().equals(this.breakPos)) {
                        return;
                    }

                    if (this.grimDisabler.getValue()) {
                        mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(Action.STOP_DESTROY_BLOCK, packetx.getPos(), packetx.getDirection()));
                    }

                    this.startPacket = true;
                } else if (packetx.getAction() == Action.STOP_DESTROY_BLOCK) {
                    if (this.breakPos == null || !packetx.getPos().equals(this.breakPos)) {
                        return;
                    }

                    if (!this.instant.getValue()) {
                        this.startPacket = false;
                        ghost = false;
                        complete = false;
                        this.switchBackToOriginal(false);
                        this.switchBackToOriginal(true);
                    }
                }
            }
        }
    }

    boolean canPlaceCrystal(BlockPos pos) {
        BlockPos obsPos = pos.down();
        BlockPos boost = obsPos.up();
        return (BlockUtil.getBlock(obsPos) == Blocks.BEDROCK || BlockUtil.getBlock(obsPos) == Blocks.OBSIDIAN)
            && BlockUtil.getClickSideStrict(obsPos) != null
            && this.noEntity(boost)
            && this.noEntity(boost.up())
            && (!ClientSetting.INSTANCE.lowVersion.getValue() || mc.world.isAir(boost.up()));
    }

    boolean noEntity(BlockPos pos) {
        for (Entity entity : BlockUtil.getEntities(new Box(pos))) {
            if (!(entity instanceof ItemEntity) && (!(entity instanceof ArmorStandEntity) || !AntiCheat.INSTANCE.ignoreArmorStand.getValue())) {
                return false;
            }
        }

        return true;
    }

    void doSwap(int slot, int inv) {
        if (!this.inventory.getValue()) {
            InventoryUtil.switchToSlot(slot);
        } else {
            InventoryUtil.inventorySwap(inv, mc.player.getInventory().selectedSlot);
        }
    }

    int findCrystal() {
        return this.inventory.getValue() ? InventoryUtil.findItemInventorySlot(Items.END_CRYSTAL) : InventoryUtil.findItem(Items.END_CRYSTAL);
    }

    int findBlock(Block block) {
        return this.inventory.getValue() ? InventoryUtil.findBlockInventorySlot(block) : InventoryUtil.findBlock(block);
    }

    boolean shouldCrystal() {
        return this.crystal.getValue() && (!this.onlyHeadBomber.getValue() || this.obsidian.isPressed()) || CevBreaker.INSTANCE.isOn();
    }

    public static double getBreakTime(BlockPos pos) {
        int slot = INSTANCE.getTool(pos);
        if (slot == -1) {
            slot = mc.player.getInventory().selectedSlot;
        }

        return INSTANCE.getBreakTime(pos, slot);
    }

    double getBreakTime(BlockPos pos, int slot) {
        return this.getBreakTime(pos, slot, this.damage.getValue());
    }

    double getBreakTime(BlockPos pos, int slot, double damage) {
        return 1.0F / this.getBlockStrength(pos, mc.player.getInventory().getStack(slot)) / 20.0F * 1000.0F * damage;
    }

    float getBlockStrength(BlockPos position, ItemStack itemStack) {
        BlockState state = mc.world.getBlockState(position);
        float hardness = state.getHardness(mc.world, position);
        if (hardness < 0.0F) {
            return 0.0F;
        }

        float i = state.isToolRequired() && !itemStack.isSuitableFor(state) ? 100.0F : 30.0F;
        return this.getDigSpeed(state, itemStack) / hardness / i;
    }

    float getDigSpeed(BlockState state, ItemStack itemStack) {
        float digSpeed = this.getDestroySpeed(state, itemStack);
        if (digSpeed > 1.0F) {
            int efficiencyModifier = EnchantmentHelper.getLevel(
                mc.world.getRegistryManager().getWrapperOrThrow(Enchantments.EFFICIENCY.getRegistryRef()).getOptional(Enchantments.EFFICIENCY).get(), itemStack
            );
            if (efficiencyModifier > 0 && !itemStack.isEmpty()) {
                digSpeed += (float)(StrictMath.pow(efficiencyModifier, 2.0) + 1.0);
            }
        }

        if (mc.player.hasStatusEffect(StatusEffects.HASTE)) {
            digSpeed *= 1.0F + (mc.player.getStatusEffect(StatusEffects.HASTE).getAmplifier() + 1) * 0.2F;
        }

        if (mc.player.hasStatusEffect(StatusEffects.MINING_FATIGUE)) {
            digSpeed *= switch (mc.player.getStatusEffect(StatusEffects.MINING_FATIGUE).getAmplifier()) {
                case 0 -> 0.3F;
                case 1 -> 0.09F;
                case 2 -> 0.0027F;
                default -> 8.1E-4F;
            };
        }

        if (mc.player.isSubmergedInWater()) {
            digSpeed *= (float)mc.player.getAttributeInstance(EntityAttributes.PLAYER_SUBMERGED_MINING_SPEED).getValue();
        }

        boolean inWeb = this.checkWeb.getValue() && tcp.PLAYER.isInWeb(mc.player) && mc.world.getBlockState(this.breakPos).getBlock() == Blocks.COBWEB;
        if ((!mc.player.isOnGround() || inWeb)
            && INSTANCE.checkGround.getValue()
            && (!this.smart.getValue() || Criticals.INSTANCE.mode.is(Criticals.Mode.Ground) && Criticals.INSTANCE.isOn() || mc.player.isFallFlying() || inWeb)) {
            digSpeed /= 5.0F;
        }

        return digSpeed < 0.0F ? 0.0F : digSpeed;
    }

    float getDestroySpeed(BlockState state, ItemStack itemStack) {
        float destroySpeed = 1.0F;
        if (itemStack != null && !itemStack.isEmpty()) {
            destroySpeed *= itemStack.getMiningSpeedMultiplier(state);
        }

        return destroySpeed;
    }

    Color getColor(double quad) {
        int sR = this.startColor.getValue().getRed();
        int sG = this.startColor.getValue().getGreen();
        int sB = this.startColor.getValue().getBlue();
        int sA = this.startColor.getValue().getAlpha();
        int eR = this.endColor.getValue().getRed();
        int eG = this.endColor.getValue().getGreen();
        int eB = this.endColor.getValue().getBlue();
        int eA = this.endColor.getValue().getAlpha();
        return new Color((int)(sR + (eR - sR) * quad), (int)(sG + (eG - sG) * quad), (int)(sB + (eB - sB) * quad), (int)(sA + (eA - sA) * quad));
    }

    Color getOutlineColor(double quad) {
        int sR = this.startOutlineColor.getValue().getRed();
        int sG = this.startOutlineColor.getValue().getGreen();
        int sB = this.startOutlineColor.getValue().getBlue();
        int sA = this.startOutlineColor.getValue().getAlpha();
        int eR = this.endOutlineColor.getValue().getRed();
        int eG = this.endOutlineColor.getValue().getGreen();
        int eB = this.endOutlineColor.getValue().getBlue();
        int eA = this.endOutlineColor.getValue().getAlpha();
        return new Color((int)(sR + (eR - sR) * quad), (int)(sG + (eG - sG) * quad), (int)(sB + (eB - sB) * quad), (int)(sA + (eA - sA) * quad));
    }

    int getTool(BlockPos pos) {
        if (this.hotBar.getValue()) {
            int index = -1;
            float CurrentFastest = 1.0F;

            for (int i = 0; i < 9; i++) {
                ItemStack stack = mc.player.getInventory().getStack(i);
                if (stack != ItemStack.EMPTY) {
                    float digSpeed = EnchantmentHelper.getLevel(
                        mc.world.getRegistryManager().getWrapperOrThrow(Enchantments.EFFICIENCY.getRegistryRef()).getOptional(Enchantments.EFFICIENCY).get(),
                        stack
                    );
                    float destroySpeed = stack.getMiningSpeedMultiplier(mc.world.getBlockState(pos));
                    if (digSpeed + destroySpeed > CurrentFastest) {
                        CurrentFastest = digSpeed + destroySpeed;
                        index = i;
                    }
                }
            }

            return index;
        } else {
            // [FPS 优化] 去掉 AtomicInteger + HashMap 分配，改用普通 int 槽位下标直接遍历
            int slot = -1;
            float CurrentFastest = 1.0F;

            for (int i = 0; i < 36; ++i) {
                ItemStack stack = mc.player.getInventory().getStack(i);
                if (!(stack.getItem() instanceof AirBlockItem)) {
                    float digSpeed = EnchantmentHelper.getLevel(
                        mc.world.getRegistryManager().getWrapperOrThrow(Enchantments.EFFICIENCY.getRegistryRef()).getOptional(Enchantments.EFFICIENCY).get(),
                        stack
                    );
                    float destroySpeed = stack.getMiningSpeedMultiplier(mc.world.getBlockState(pos));
                    if (digSpeed + destroySpeed > CurrentFastest) {
                        CurrentFastest = digSpeed + destroySpeed;
                        slot = i;
                    }
                }
            }

            return slot;
        }
    }

    private boolean shouldYawStep() {
        return this.whenElytra.getValue() || !mc.player.isFallFlying() && (!ElytraFly.INSTANCE.isOn() || !ElytraFly.INSTANCE.isFallFlying())
            ? this.yawStep.getValue() && !Velocity.INSTANCE.noRotation()
            : false;
    }

    boolean isAir(BlockPos breakPos) {
        return mc.world.isAir(breakPos) || BlockUtil.getBlock(breakPos) == Blocks.FIRE && BlockUtil.hasCrystal(breakPos);
    }

    public static boolean unbreakable(BlockPos blockPos) {
        Block block = mc.world.getBlockState(blockPos).getBlock();
        return !(block instanceof AirBlock) && (block.getHardness() == -1.0F || block.getHardness() == 100.0F);
    }

    private enum Animation {
        Center,
        Grow,
        Up,
        Down,
        Oscillation,
        None;

    }

    public enum Page {
        General,
        Check,
        Place,
        Rotation,
        Render;

    }

    public enum ToolSwitchMode {
        None,
        Delay,
        Silent;

    }
}
