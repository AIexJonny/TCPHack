// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.client;

import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.movement.MovementSync;
import team.tcp.mod.modules.settings.enums.Placement;
import team.tcp.mod.modules.settings.enums.SnapBack;
import team.tcp.mod.modules.settings.enums.SwingSide;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;

public class AntiCheat
extends Module {
    public static AntiCheat INSTANCE;
    public final EnumSetting<Page> page = this.add(new EnumSetting<Page>("Page", Page.General).setChinese("页签"));
    public final BooleanSetting attackCDFix = this.add(new BooleanSetting("TrueAttackCD", false, () -> this.page.is(Page.General)).setChinese("真实攻击CD"));
    public final BooleanSetting multiPlace = this.add(new BooleanSetting("MultiPlace", true, () -> this.page.is(Page.General)).setChinese("多方块放置"));
    public final BooleanSetting packetPlace = this.add(new BooleanSetting("PacketPlace", true, () -> this.page.is(Page.General)).setChinese("数据包放置"));
    public final BooleanSetting attackRotate = this.add(new BooleanSetting("AttackRotation", false, () -> this.page.is(Page.General)).setChinese("攻击旋转"));
    public final BooleanSetting invSwapBypass = this.add(new BooleanSetting("PickSwap", false, () -> this.page.is(Page.General)).setChinese("拾取切换"));
    public final BooleanSetting priorHotbar = this.add(new BooleanSetting("PriorHotbar", false, () -> this.page.is(Page.General)).setChinese("优先快捷栏"));
    public final SliderSetting ieRange = this.add(new SliderSetting("InteractEntityRange", 3.0, 0.0, 8.0, 0.1, () -> this.page.is(Page.General)).setChinese("交互范围"));
    public final SliderSetting boxSize = this.add(new SliderSetting("HitBoxSize", 0.6, 0.0, 1.0, 0.01, () -> this.page.is(Page.General)).setChinese("碰撞箱大小"));
    public final SliderSetting attackDelay = this.add(new SliderSetting("BreakDelay", 0.2, 0.0, 1.0, 0.01, () -> this.page.is(Page.General)).setSuffix("s").setChinese("破坏延迟"));
    public final BooleanSetting noBadSlot = this.add(new BooleanSetting("NoBadSlot", false, () -> this.page.is(Page.General)).setChinese("禁止坏槽"));
    public final EnumSetting<Placement> placement = this.add(new EnumSetting<Placement>("Placement", Placement.Vanilla, () -> this.page.is(Page.General)).setChinese("放置模式"));
    public final BooleanSetting upDirectionLimit = this.add(new BooleanSetting("UPDirectionLimit", true, () -> this.page.is(Page.General) && this.placement.is(Placement.NCP)).setChinese("向上限制"));
    public final EnumSetting<SwingSide> interactSwing = this.add(new EnumSetting<SwingSide>("InteractSwing", SwingSide.All, () -> this.page.is(Page.General)).setChinese("交互摆动"));
    public final EnumSetting<SwingSide> attackSwing = this.add(new EnumSetting<SwingSide>("AttackSwing", SwingSide.All, () -> this.page.is(Page.General)).setChinese("攻击摆动"));
    public final BooleanSetting grimRotation = this.add(new BooleanSetting("GrimRotation", false, () -> this.page.is(Page.Rotation)).setChinese("Grim旋转"));
    public final EnumSetting<SnapBack> snapBackEnum = this.add(new EnumSetting<SnapBack>("SnapBack", SnapBack.None, () -> this.page.is(Page.Rotation)).setChinese("回拉模式"));
    public final BooleanSetting look = this.add(new BooleanSetting("Look", true, () -> this.page.is(Page.Rotation)).setChinese("看向目标"));
    public final SliderSetting rotateTime = this.add(new SliderSetting("LookTime", 0.5, 0.0, 1.0, 0.01, () -> this.page.is(Page.Rotation)).setChinese("注视时长"));
    public final BooleanSetting random = this.add(new BooleanSetting("Random", true, () -> this.page.is(Page.Rotation)).setChinese("随机"));
    public final SliderSetting steps = this.add(new SliderSetting("Steps", 0.6, 0.0, 1.0, 0.01, () -> this.page.is(Page.Rotation)).setChinese("步数"));
    public final BooleanSetting serverSide = this.add(new BooleanSetting("ServerSide", false, () -> this.page.is(Page.Rotation)).setChinese("服务端渲染"));
    public final BooleanSetting fullPackets = this.add(new BooleanSetting("FullPackets", false, () -> this.page.is(Page.Rotation)).setParent().setChinese("完整数据包"));
    public final BooleanSetting force = this.add(new BooleanSetting("AlwaysSend", false, () -> this.page.is(Page.Rotation) && this.fullPackets.isOpen()).setChinese("始终发送"));
    public final BooleanSetting forceSync = this.add(new BooleanSetting("ForceSync", true, () -> this.page.is(Page.Rotation)).setChinese("强制同步"));
    public final BooleanSetting interactRotation = this.add(new BooleanSetting("InteractRotation", false, () -> this.page.is(Page.Rotation)).setChinese("交互旋转"));
    /**
     * 旋转量化（GCD）。
     *
     * 服务端反作弊会检查 yaw/pitch 的变化量能否由 vanilla 鼠标产生——即必须是鼠标灵敏度
     * 粒度的整数倍。模块直接 aim 产生的是任意浮点角度，不量化就是最容易识别的旋转特征。
     * 默认开启；仅在需要「完全按给定角度」的场景（如某些服务于特定反作弊的调试）才关掉。
     */
    public final BooleanSetting gcdFix = this.add(new BooleanSetting("GcdFix", true, () -> this.page.is(Page.Rotation)).setChinese("旋转量化"));
    public final BooleanSetting detectDouble = this.add(new BooleanSetting("DetectDouble", true, () -> this.page.is(Page.Misc)).setChinese("检测双击"));
    public final SliderSetting doubleMineTimeout = this.add(new SliderSetting("DoubleTimeout", 2.0, 0.0, 3.0, 0.1, () -> this.page.is(Page.Misc)).setSuffix("*").setChinese("双击超时"));
    public final SliderSetting minTimeout = this.add(new SliderSetting("MinTimeout", 2.0, 0.0, 10.0, 0.1, () -> this.page.is(Page.Misc)).setSuffix("s").setChinese("最短超时"));
    public final SliderSetting breakTimeout = this.add(new SliderSetting("BreakFailed", 1.5, 0.0, 3.0, 0.1, () -> this.page.is(Page.Misc)).setSuffix("*").setChinese("破坏失败"));
    public final BooleanSetting ignoreArmorStand = this.add(new BooleanSetting("IgnoreArmorStand", false, () -> this.page.is(Page.Misc)).setChinese("忽略盔甲架"));
    public final BooleanSetting closeScreen = this.add(new BooleanSetting("CloseScreen", false, () -> this.page.is(Page.Misc)).setChinese("关闭界面"));
    /**
     * 同步调试。
     *
     * 打开后会在日志里打印服务端下发的每一个位置同步包（原始 flags、位移增量、传送 id），
     * 以及每个 tick 我们额外补发的旋转包数量。用于定位「服务端不停纠正位置 / 走路回弹」。
     * 默认关闭，不影响正常游戏。
     */
    public final BooleanSetting debugSync = this.add(new BooleanSetting("DebugSync", false, () -> this.page.is(Page.Misc)).setChinese("同步调试"));
    public final EnumSetting<Motion> motion = this.add(new EnumSetting<Motion>("Motion", Motion.Position, () -> this.page.getValue() == Page.Predict).setChinese("模式"));
    public final SliderSetting predictTicks = this.add(new SliderSetting("Predict", 4, 0, 10, () -> this.page.getValue() == Page.Predict).setSuffix("ticks").setChinese("预测刻"));
    public final SliderSetting simulation = this.add(new SliderSetting("Simulation", 5.0, 0.0, 20.0, 1.0, () -> this.page.getValue() == Page.Predict).setChinese("模拟"));
    public final SliderSetting maxMotionY = this.add(new SliderSetting("MaxMotionY", 0.34, 0.0, 2.0, 0.01, () -> this.page.getValue() == Page.Predict).setChinese("最大Y速"));
    public final BooleanSetting step = this.add(new BooleanSetting("Step", false, () -> this.page.getValue() == Page.Predict).setChinese("台阶"));
    public final BooleanSetting doubleStep = this.add(new BooleanSetting("DoubleStep", false, () -> this.page.getValue() == Page.Predict).setChinese("双台阶"));
    public final BooleanSetting jump = this.add(new BooleanSetting("Jump", false, () -> this.page.getValue() == Page.Predict).setChinese("跳跃"));
    public final BooleanSetting inBlockPause = this.add(new BooleanSetting("InBlockPause", true, () -> this.page.getValue() == Page.Predict).setChinese("方块内暂停"));

    public AntiCheat() {
        super("AntiCheat", Module.Category.Client);
        this.setChinese("\u53cd\u4f5c\u5f0a\u9009\u9879");
        INSTANCE = this;
    }

    public boolean movementSync() {
        return MovementSync.INSTANCE.isOn();
    }

    public static double getOffset() {
        if (INSTANCE != null) {
            return AntiCheat.INSTANCE.boxSize.getValue() / 2.0;
        }
        return 0.3;
    }

    @Override
    public void enable() {
        this.state = true;
    }

    @Override
    public void disable() {
        this.state = true;
    }

    @Override
    public boolean isOn() {
        return true;
    }

    public static enum Page {
        General,
        Rotation,
        Misc,
        Predict;

    }

    public static enum Motion {
        Velocity,
        Position;

    }
}

