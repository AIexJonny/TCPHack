// 本文件为 TCP Client 原创实现（beta9）。
// 参考项目来源：WaveXinAddon me.waltom.wavexin.modules.elytraflypath.ElytraFlyPath
// 迁移说明见 docs/版本记录.md 的 beta9 条目。
package team.tcp.mod.modules.impl.movement;

import net.minecraft.network.packet.s2c.common.DisconnectS2CPacket;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.TravelEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.world.XaeroWaypointBridge;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.EnumSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 鞘翅路径飞行：朝指令设定的 (X,Z) 直线飞过去，到了就停下（可选自动断开）。
 *
 * <h2>和参考项目（WaveXin 的 ElytraFlyPath）的关系</h2>
 * <b>只借鉴了"要做什么"，没有照搬"怎么做"</b>：
 * <ul>
 *   <li>参考项目在每个 travel 事件里**直接改写玩家速度**（{@code setVelocity} + {@code move(SELF)}），
 *       等于自己实现了一套鞘翅物理，和本端已有的 {@link ElytraFly} 会互相打架。</li>
 *   <li>本模块改为**只负责方向**：每 tick 把玩家视线转向目标、按住前进键，
 *       真正的飞行（速度、爬升、烟花、防摔）全部交给本端的 {@link ElytraFly}（Control 模式）。
 *       依据：{@code ElytraFly.onMove} → {@code MovementUtil.directionSpeed(speed)} 的方向来自
 *       {@code mc.player.getYaw()} 与 {@code player.input.movementForward}，所以"改朝向 + 按前进"就是转向。</li>
 *   <li>状态同步：本模块开启时会顺带开启 {@link ElytraFly}，关闭时**只关掉自己开的那一次**
 *       （{@code weEnabledElytraFly} 记账），不会去关玩家原本就开着的鞘翅飞行。</li>
 *   <li>被砍掉的参考项目设置：速度递增/上限滑块（速度归 {@link ElytraFly} 管）、空中起飞
 *       （{@link ElytraFly} 自带 AutoStart/InstantFly）。</li>
 *   <li>保留的参考项目设置：<b>Xaero 临时路径点</b> —— 走纯反射的
 *       {@link XaeroWaypointBridge}（不声明 Xaero 依赖，没装就是静默不可用 + 一条提示）。</li>
 * </ul>
 *
 * <h2>坐标从哪来</h2>
 * 不走 GUI，用指令 {@code .path <x> <z>} 设定（见 {@code PathCommand}），
 * {@code .path} 查看当前目标、{@code .path clear} 清除、{@code .path stop} 停止。
 * 设定坐标后会自动开启本模块（前提是身上带着鞘翅）。
 */
public class ElytraFlyPath
extends Module {
    public static ElytraFlyPath INSTANCE;

    /** 目标坐标。用 {@code int} 存方块坐标，和参考项目的 TargetCoordinateSetting 取值范围一致（±30000000）。 */
    public static final int MAX_COORDINATE = 30000000;

    private int targetX;
    private int targetZ;
    private boolean hasTarget;

    // ---------------- 设置（刻意保持精简：速度相关的都在 ElytraFly 里） ----------------

    /** 下界坐标换算：按主世界输入的坐标，在本界飞行时自动除以 8（与参考项目 ElytraFlightLogic.targetCoordinate 一致） */
    private final BooleanSetting netherPos = this.add(new BooleanSetting("NetherPos", false).setChinese("下界坐标换算"));

    /** 到达距离（水平 2D 距离，格） */
    private final SliderSetting arrivalDistance = this.add(
        new SliderSetting("ArrivalDistance", 5.0, 1.0, 128.0, 1.0).setSuffix(" \u683c").setChinese("到达距离"));

    /** 到达后自动关闭本模块 */
    private final BooleanSetting autoStop = this.add(new BooleanSetting("AutoStopOnArrival", true).setChinese("到达后停止"));

    /** 到达后断开与服务器的连接 */
    private final BooleanSetting autoQuit = this.add(new BooleanSetting("AutoQuitServer", false).setChinese("到达后自动断开"));

    /** 自己所在的区块还没加载出来时紧急刹车（参考项目 autoStop 的行为） */
    private final BooleanSetting stopUnloaded = this.add(new BooleanSetting("StopUnloaded", true).setChinese("未加载区块停止"));

    /**
     * 飞行俯仰角。
     *
     * <p>为什么需要这个：{@link ElytraFly} 的 Control 模式在**没开自动烟花**时，
     * 水平方向取自视线向量（yaw + pitch），pitch 为正会往下扎。
     * 开了自动烟花则水平方向只看 yaw，本项基本不起作用。默认 0（水平飞）。
     */
    private final SliderSetting flightPitch = this.add(
        new SliderSetting("FlightPitch", 0.0, -90.0, 90.0, 1.0).setSuffix(" \u00b0").setChinese("飞行俯仰"));

    /**
     * 是否往 Xaero 小地图里放一个临时路径点。
     *
     * <p>自己是折叠组的表头（{@code setParent()}），默认**折叠**——
     * 颜色设置只有展开后才显示。子项必须紧跟在它后面声明，
     * 且可见性用 {@code this.xaeroWaypoint::isOpen}（GUI 的折叠判定就是靠这个，见 ModuleButton.isChildOf）。
     */
    private final BooleanSetting xaeroWaypoint = this.add(
        new BooleanSetting("XaeroWaypoint", true).setParent().setChinese("Xaero路径点"));

    /**
     * 路径点颜色（Xaero 的 16 色 + 随机）。
     *
     * <p>用枚举而不是颜色选择器：Xaero 只认 0~15 的颜色**下标**，自由取色没有意义。
     */
    private final EnumSetting<WaypointColor> xaeroColor = this.add(
        new EnumSetting<WaypointColor>("XaeroColor", WaypointColor.RANDOM, this.xaeroWaypoint::isOpen).setChinese("路径点颜色"));

    // ---------------- 运行状态 ----------------

    /** Xaero 桥接：整个模块共用一个实例（内部会缓存解析好的反射成员） */
    private final XaeroWaypointBridge xaeroBridge = new XaeroWaypointBridge();

    /** 我们建的那一个临时路径点。删的时候原样交回去 —— 不按名字/坐标搜，免得误删玩家自己的路径点 */
    private XaeroWaypointBridge.WaypointHandle temporaryWaypoint;

    /** 这一 tick 判定为"已到达"，交给 finishArrival 收尾 */
    private boolean arrived;

    /** 已经到过目标但模块没关（autoStop=false），用来抑制重复提示 */
    private boolean reached;

    /** 本次是**我们**替玩家打开的 ElytraFly，关模块时要还原 */
    private boolean weEnabledElytraFly;

    /** 未滑翔提示只说一次 */
    private boolean warnedNotGliding;

    public ElytraFlyPath() {
        super("ElytraFlyPath", "\u671d\u6307\u5b9a\u5750\u6807\u76f4\u7ebf\u98de\u884c\uff08\u6307\u4ee4\u8bbe\u5b9a\u5750\u6807\uff09", Module.Category.World);
        this.setChinese("\u9798\u7fc5\u8def\u5f84\u98de\u884c");
        INSTANCE = this;
    }

    // ==================== 目标坐标 ====================

    /** 由 {@code .path <x> <z>} 调用。返回值仅用于回显。 */
    public void setTarget(int x, int z) {
        this.targetX = MathHelper.clamp(x, -MAX_COORDINATE, MAX_COORDINATE);
        this.targetZ = MathHelper.clamp(z, -MAX_COORDINATE, MAX_COORDINATE);
        this.hasTarget = true;
        this.reached = false;
        this.warnedNotGliding = false;
    }

    public void clearTarget() {
        this.hasTarget = false;
        this.reached = false;
        this.arrived = false;
    }

    public boolean hasTarget() {
        return this.hasTarget;
    }

    /** 原始输入坐标 */
    public int getRawTargetX() {
        return this.targetX;
    }

    public int getRawTargetZ() {
        return this.targetZ;
    }

    /** 实际飞向的坐标（考虑「下界坐标换算」） */
    public int getTargetX() {
        return this.convert(this.targetX);
    }

    public int getTargetZ() {
        return this.convert(this.targetZ);
    }

    /**
     * 坐标换算：开了「下界坐标换算」时把输入坐标当成主世界坐标，除以 8 得到本界坐标。
     *
     * <p>{@code floorDiv} 而不是 {@code /}：负数下 {@code -100/8 = -12}，而 {@code floorDiv(-100,8) = -13}，
     * 前者会在跨 0 时整体偏一格（参考项目同样用 {@code Math.floorDiv}）。
     */
    private int convert(int coordinate) {
        return this.netherPos.getValue() ? Math.floorDiv(coordinate, 8) : coordinate;
    }

    /** 与目标的水平距离；没有目标时返回 -1 */
    public double distance2D() {
        if (!this.hasTarget || Module.nullCheck()) {
            return -1.0;
        }
        double dx = this.getTargetX() - mc.player.getX();
        double dz = this.getTargetZ() - mc.player.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ==================== 生命周期 ====================

    @Override
    public void onEnable() {
        this.arrived = false;
        this.reached = false;
        this.warnedNotGliding = false;

        if (Module.nullCheck()) {
            this.disable();
            return;
        }
        if (!this.hasTarget) {
            this.sendMessage("\u00a7c\u5c1a\u672a\u8bbe\u5b9a\u76ee\u6807\u5750\u6807\u3002\u7528\u6cd5\uff1a\u00a7f"
                    + team.tcp.tcp.getPrefix() + "path <x> <z>");
            this.disable();
            return;
        }
        if (!this.hasElytra()) {
            this.sendMessage("\u00a7c\u80f8\u7532\u4f4d\u6ca1\u6709\u9798\u7fc5\uff0c\u65e0\u6cd5\u98de\u884c");
            this.disable();
            return;
        }

        // 状态同步：飞行部分用本端的鞘翅飞行，这里只负责把它打开并记账
        this.weEnabledElytraFly = false;
        if (ElytraFly.INSTANCE != null && ElytraFly.INSTANCE.isOff()) {
            ElytraFly.INSTANCE.enable();
            // enable() 可能被授权门禁拦下，只有真的开了才记账，避免关模块时误关
            this.weEnabledElytraFly = ElytraFly.INSTANCE.isOn();
        }

        this.sendMessage("\u00a7a\u5df2\u5f00\u59cb\u98de\u5411 \u00a7f" + this.getTargetX() + ", " + this.getTargetZ()
                + "\u00a7a\uff08\u76f4\u7ebf\u8ddd\u79bb \u00a7f" + String.format("%.0f", this.distance2D()) + " \u00a7a\u683c\uff09");

        this.addXaeroWaypoint();
    }

    @Override
    public void onDisable() {
        this.arrived = false;
        this.reached = false;

        this.removeXaeroWaypoint();

        // 只关掉自己开的那一次；玩家原本开着的鞘翅飞行不动
        if (this.weEnabledElytraFly && ElytraFly.INSTANCE != null && ElytraFly.INSTANCE.isOn()) {
            ElytraFly.INSTANCE.disable();
        }
        this.weEnabledElytraFly = false;
    }

    @Override
    public void onLogout() {
        // 退出世界后 ElytraFly 的状态由它自己维护，别在下一个世界误关
        this.weEnabledElytraFly = false;
        this.arrived = false;
        this.reached = false;
        this.warnedNotGliding = false;
        // 路径点属于**上一个世界**的集合，这里尽力删一次；失败也只丢一个临时点，不会存盘
        this.removeXaeroWaypoint();
    }

    // ==================== 主循环 ====================

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (Module.nullCheck() || !this.hasTarget) {
            return;
        }
        if (this.arrived) {
            this.finishArrival();
            return;
        }

        // 没在滑翔就什么都不做：不按前进键，免得变成"走着去"
        if (ElytraFly.INSTANCE == null || !ElytraFly.INSTANCE.isFallFlying()) {
            if (!this.warnedNotGliding) {
                this.warnedNotGliding = true;
                this.sendMessage("\u00a77\u5c1a\u672a\u6ed1\u7fd4\uff1a\u8bf7\u5148\u8d77\u98de\u5e76\u6253\u5f00\u9798\u7fc5"
                        + "\uff08\u53ef\u5728\u300c\u9798\u7fc5\u98de\u884c\u300d\u91cc\u5f00 InstantFly\uff09");
            }
            return;
        }
        this.warnedNotGliding = false;

        // 自己所在区块没加载 → 紧急刹车（防止一头扎进未加载地形）
        if (this.stopUnloaded.getValue() && !this.isChunkLoaded(mc.player.getChunkPos().x, mc.player.getChunkPos().z)) {
            this.stopMotion();
            return;
        }

        double dx = this.getTargetX() - mc.player.getX();
        double dz = this.getTargetZ() - mc.player.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);

        if (distance <= this.arrivalDistance.getValue()) {
            this.arrived = true;
            this.finishArrival();
            return;
        }

        // 已经到过又飞走了（autoStop=false 的情况）→ 重新开始跟
        if (this.reached) {
            this.reached = false;
        }

        // 转向目标：MC 的 yaw 以 +Z 为 0、向东（+X）为 -90，故取 atan2(-dx, dz)
        float yaw = (float)Math.toDegrees(Math.atan2(-dx, dz));
        mc.player.setYaw(yaw);
        mc.player.setPitch((float)this.flightPitch.getValue());

        // 前进键：ElytraFly 的 Control 模式靠 player.input.movementForward 取方向
        mc.options.forwardKey.setPressed(true);
    }

    /**
     * 未加载区块时把水平/垂直速度清零。
     *
     * <p>放在 travel 事件里（而不是 UpdateEvent）是因为这里才能**取消原版移动**：
     * {@code TravelEvent} 被 cancel 后原版 travel 不再执行，只有我们显式调用
     * {@code move(SELF, ...)} 才动，与 {@link ElytraFly} 的做法一致。
     */
    @EventListener
    public void onTravel(TravelEvent event) {
        if (event.isPost() || Module.nullCheck() || !this.stopUnloaded.getValue() || !this.hasTarget) {
            return;
        }
        // travel 事件对所有玩家实体都会发，必须确认是自己
        if (event.getEntity() != mc.player) {
            return;
        }
        if (!this.isChunkLoaded(mc.player.getChunkPos().x, mc.player.getChunkPos().z)) {
            this.stopMotion();
            event.cancel();
        }
    }

    // ==================== 收尾 ====================

    /** 到达后的处理顺序：先停车 → 提示 → 关模块（顺带同步关鞘翅飞行）→ 真断开 */
    private void finishArrival() {
        this.arrived = false;
        this.reached = true;
        this.stopMotion();

        this.sendMessage("\u00a7a\u5df2\u5230\u8fbe\u76ee\u6807 \u00a7f" + this.getTargetX() + ", " + this.getTargetZ());

        if (this.autoStop.getValue()) {
            this.disable();
        }
        if (this.autoQuit.getValue()) {
            this.disconnect();
        }
    }

    private void stopMotion() {
        if (Module.nullCheck()) {
            return;
        }
        mc.player.setVelocity(0.0, 0.0, 0.0);
    }

    /**
     * 真正断开与服务器的连接。
     *
     * <p>用 {@code getConnection().disconnect(...)} 而不是 {@code AutoLog} 里那种
     * {@code onDisconnect(new DisconnectS2CPacket(...))}：后者只是本地假装断开回主菜单，
     * 服务端那边连接还挂着（AutoLog 需要"人物立刻下线但连接留着"才那么写）。
     * 这里是"飞到了就走"，要的是真断开。
     */
    private void disconnect() {
        if (mc.getNetworkHandler() == null) {
            return;
        }
        mc.getNetworkHandler().getConnection().disconnect(
                Text.literal("\u00a7b[TCP] \u00a7f\u5df2\u5230\u8fbe\u76ee\u6807\u5750\u6807\uff0c\u81ea\u52a8\u65ad\u5f00"));
    }

    // ==================== Xaero 临时路径点 ====================

    /**
     * 在目标位置放一个 Xaero 临时路径点，方便在小地图上看着飞。
     *
     * <p>Y 用**玩家当前高度**：目标只有 (X,Z)，Xaero 的路径点必须有三轴坐标，
     * 用玩家高度至少保证它落在小地图的正确方向上（参考项目同样这么处理）。
     *
     * <p>不可用时**只提示一次**、不重复刷屏 —— 这是纯反射的可选集成，
     * 没装 Xaero 是完全正常的情况，不该每次开关都报错。
     */
    private void addXaeroWaypoint() {
        if (!this.xaeroWaypoint.getValue() || Module.nullCheck()) {
            return;
        }
        if (!this.xaeroBridge.isAvailable()) {
            this.sendMessage("\u00a77Xaero \u8def\u5f84\u70b9\u672a\u521b\u5efa\uff1a\u00a7f" + this.xaeroBridge.unavailableReason());
            return;
        }

        WaypointColor color = this.xaeroColor.getValue();
        int colorId = color == WaypointColor.RANDOM ? ThreadLocalRandom.current().nextInt(16) : color.colorId();
        XaeroWaypointBridge.Result result = this.xaeroBridge.createTemporary(
                new BlockPos(this.getTargetX(), mc.player.getBlockY(), this.getTargetZ()),
                "\u9798\u7fc5\u8def\u5f84", "TP", colorId);
        if (result.created()) {
            this.temporaryWaypoint = result.handle();
        } else {
            this.sendMessage("\u00a77Xaero \u8def\u5f84\u70b9\u672a\u521b\u5efa\uff1a\u00a7f" + result.status()
                    + (result.detail().isEmpty() ? "" : " (" + result.detail() + ")"));
        }
    }

    /** 删掉我们建的那个临时路径点（失败只提示，不影响关闭流程）。 */
    private void removeXaeroWaypoint() {
        XaeroWaypointBridge.WaypointHandle handle = this.temporaryWaypoint;
        if (handle == null) {
            return;
        }
        XaeroWaypointBridge.Result result = this.xaeroBridge.remove(handle);
        // 无论成败都放手：留着 handle 只会在下次开启时被覆盖，反而掩埋失败
        this.temporaryWaypoint = null;
        if (!result.removed()) {
            this.sendMessage("\u00a77Xaero \u8def\u5f84\u70b9\u5220\u9664\u5931\u8d25\uff1a\u00a7f" + result.status()
                    + (result.detail().isEmpty() ? "" : " (" + result.detail() + ")"));
        }
    }

    // ==================== 工具 ====================

    private boolean hasElytra() {
        if (Module.nullCheck()) {
            return false;
        }
        return mc.player.getEquippedStack(net.minecraft.entity.EquipmentSlot.CHEST).getItem() instanceof net.minecraft.item.ElytraItem;
    }

    private boolean isChunkLoaded(int chunkX, int chunkZ) {
        return mc.world != null && mc.world.getChunkManager().isChunkLoaded(chunkX, chunkZ);
    }

    @Override
    public String getInfo() {
        if (!this.hasTarget) {
            return null;
        }
        double distance = this.distance2D();
        if (distance < 0.0) {
            return this.getTargetX() + ", " + this.getTargetZ();
        }
        return String.format("%.0f \u683c", distance);
    }

    /**
     * Xaero 路径点颜色。
     *
     * <p>常量名与 {@code colorId} 的对应关系照 Xaero 自己的颜色表（0~15），
     * {@link #RANDOM} 用 -1 表示"每次随机"（与参考项目一致）。
     * 中文名走中央词表的枚举值表（{@code TranslationDict.VALUE_PAIRS}）。
     */
    public enum WaypointColor {
        RANDOM(-1),
        BLACK(0),
        DARK_BLUE(1),
        DARK_GREEN(2),
        DARK_AQUA(3),
        DARK_RED(4),
        DARK_PURPLE(5),
        GOLD(6),
        GRAY(7),
        DARK_GRAY(8),
        BLUE(9),
        GREEN(10),
        AQUA(11),
        RED(12),
        PURPLE(13),
        YELLOW(14),
        WHITE(15);

        private final int colorId;

        WaypointColor(int colorId) {
            this.colorId = colorId;
        }

        public int colorId() {
            return this.colorId;
        }
    }
}
