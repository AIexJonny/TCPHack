// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.client;

import baritone.api.BaritoneAPI;
import baritone.api.Settings;
import baritone.api.IBaritone;
import baritone.api.pathing.calc.IPathingControlManager;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.ICustomGoalProcess;
import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import net.minecraft.block.Block;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * Baritone 联动模块。
 *
 * ⚠️ **本类只能在 Baritone 存在时被加载**（即 {@code BaritoneUtil.loaded == true}）。
 *
 * 它直接引用 {@code baritone.api.*} 类型，而 Baritone 是**可选依赖**（`build.gradle` 里
 * `include` 被注释掉，玩家需自行安装）。因此本类**没有任何代码层面的空值守护** ——
 * 安全性完全依赖「JVM 惰性类加载」这一隐含契约：
 *
 * <ul>
 *   <li>{@code ModuleManager.init()} 只在 {@code BaritoneUtil.loaded} 为真时才
 *       {@code new BaritoneModule()}，因此没装 Baritone 时本类根本不会被初始化；</li>
 *   <li>{@code BaritoneUtil} 的各个方法用 {@code if (loaded)} 包住对本类的调用，
 *       同理不会触发加载；</li>
 *   <li>{@code AutoFollow} 则用 {@code catch (NoClassDefFoundError | Exception)} 显式兜底。</li>
 * </ul>
 *
 * **改动本类或任何引用本类的地方时必须留意**：一旦在 {@code loaded} 判断之外引用它，
 * 没装 Baritone 的机器就会抛 {@code NoClassDefFoundError}（问题清单 #16）。
 * 新增入口请统一走 {@code BaritoneUtil} 的软桥接方法，不要直接引用本类。
 */
public class BaritoneModule
extends Module {
    public static BaritoneModule INSTANCE;
    private final SliderSetting rangeConfig = this.add(new SliderSetting("Range", 4.0, 1.0, 5.0).setChinese("范围"));
    private final BooleanSetting placeConfig = this.add(new BooleanSetting("Place", true).setChinese("放置"));
    private final BooleanSetting breakConfig = this.add(new BooleanSetting("Break", true).setChinese("挖掘"));
    private final BooleanSetting sprintConfig = this.add(new BooleanSetting("Sprint", true).setChinese("疾跑"));
    private final BooleanSetting inventoryConfig = this.add(new BooleanSetting("UseInventory", false).setChinese("使用背包"));
    private final BooleanSetting vinesConfig = this.add(new BooleanSetting("Vines", true).setChinese("爬藤"));
    private final BooleanSetting jump256Config = this.add(new BooleanSetting("JumpAt256", false).setChinese("256跳跃"));
    private final BooleanSetting waterBucketFallConfig = this.add(new BooleanSetting("WaterBucketFall", false).setChinese("水桶落地"));
    private final BooleanSetting parkourConfig = this.add(new BooleanSetting("Parkour", true).setChinese("跑酷"));
    private final BooleanSetting parkourPlaceConfig = this.add(new BooleanSetting("ParkourPlace", false).setChinese("跑酷放置"));
    private final BooleanSetting parkourAscendConfig = this.add(new BooleanSetting("ParkourAscend", true).setChinese("跑酷上爬"));
    private final BooleanSetting diagonalAscendConfig = this.add(new BooleanSetting("DiagonalAscend", false).setChinese("对角上爬"));
    private final BooleanSetting diagonalDescendConfig = this.add(new BooleanSetting("DiagonalDescend", false).setChinese("对角下爬"));
    private final BooleanSetting mineDownConfig = this.add(new BooleanSetting("MineDownward", true).setChinese("向下挖掘"));
    private final BooleanSetting legitMineConfig = this.add(new BooleanSetting("LegitMine", false).setChinese("正常挖掘"));
    private final BooleanSetting logOnArrivalConfig = this.add(new BooleanSetting("LogOnArrival", false).setChinese("到达登出"));
    private final BooleanSetting freeLookConfig = this.add(new BooleanSetting("FreeLook", true).setChinese("自由视角"));
    private final BooleanSetting antiCheatConfig = this.add(new BooleanSetting("AntiCheat", true).setChinese("反作弊兼容"));
    private final BooleanSetting strictLiquidConfig = this.add(new BooleanSetting("Strict-Liquid", false).setChinese("严格液体"));
    private final BooleanSetting censorCoordsConfig = this.add(new BooleanSetting("CensorCoords", false).setChinese("隐私坐标"));
    private final BooleanSetting censorCommandsConfig = this.add(new BooleanSetting("CensorCommands", false).setChinese("隐私指令"));
    private final BooleanSetting chatControl = this.add(new BooleanSetting("ChatControl", false).setChinese("聊天控制"));
    private final BooleanSetting debugConfig = this.add(new BooleanSetting("Debug", false).setChinese("调试"));

    public BaritoneModule() {
        super("Baritone", Module.Category.Client);
        // 不要在这里 subscribe：Module.enable() 会订阅、disable() 会退订。
        // 构造期订阅会导致启用后重复注册，每个事件触发两次，且禁用期间仍在监听。
        INSTANCE = this;
        this.setChinese("\u5bfb\u8def\u8bbe\u7f6e");
    }

    /* —— 聊天前缀保护（由 ClientSetting 的 BaritonePrefixGuard 驱动） —— */

    /** 是否已经改过 Baritone 的设置（改过才需要还原） */
    private static boolean prefixGuardApplied;
    /** 改动前的原值，关闭保护时原样还回去 */
    private static Boolean savedPrefixControl;
    private static String savedPrefix;

    /**
     * 让 Baritone 只认「带前缀」的指令。
     *
     * <p><b>为什么需要</b>：Baritone 的 {@code prefixControl=false} 时，它会把<b>任意</b>聊天内容
     * 当成指令解析 —— 在聊天框里打一个 {@code c}（取消寻路）或 {@code ?}（帮助）都会被它吃掉，
     * 玩家想说的话根本发不出去（业主实机截图：{@code [Baritone] c → ok canceled}）。
     * 打开保护后改成必须写 {@code #c} / {@code #?} / {@code #goal ...}，裸字母不再触发。
     *
     * <p>只动 {@code prefixControl} 与空前缀兜底，不碰 {@code chatControl}：
     * 关掉保护时会把原值还原，Baritone 自身的设置文件语义不变。
     */
    public static void applyChatPrefixGuard(boolean guard) {
        Settings settings = BaritoneAPI.getSettings();
        if (guard) {
            if (!prefixGuardApplied) {
                savedPrefixControl = settings.prefixControl.value;
                savedPrefix = settings.prefix.value;
                prefixGuardApplied = true;
            }
            settings.prefixControl.value = true;
            if (settings.prefix.value == null || settings.prefix.value.isEmpty()) {
                settings.prefix.value = "#";
            }
        } else if (prefixGuardApplied) {
            settings.prefixControl.value = savedPrefixControl;
            if (savedPrefix != null) {
                settings.prefix.value = savedPrefix;
            }
            prefixGuardApplied = false;
        }
    }

    /** 调用期间临时关掉 Baritone 的聊天解析，保证这条内容真的发到服务器。 */
    public static void sendChatUnfiltered(String message) {
        Settings settings = BaritoneAPI.getSettings();
        boolean previous = settings.chatControl.value;
        try {
            settings.chatControl.value = false;
            if (BaritoneModule.mc.getNetworkHandler() != null) {
                BaritoneModule.mc.getNetworkHandler().sendChatMessage(message);
            }
        } finally {
            settings.chatControl.value = previous;
        }
    }

    /** 只在「前缀保护已被外部改回去」时补一次，见 BaritoneUtil.ensureChatPrefixGuard。 */
    public static void ensureChatPrefixGuard() {
        Settings settings = BaritoneAPI.getSettings();
        if (settings == null) {
            return;
        }
        boolean ok = settings.prefixControl.value
            && settings.prefix.value != null && !settings.prefix.value.isEmpty();
        if (!ok) {
            applyChatPrefixGuard(true);
        }
    }

    public static void forward() {
        ICustomGoalProcess customGoalProcess;
        Direction direction = BaritoneModule.mc.player.getHorizontalFacing();
        int x = BaritoneModule.mc.player.getBlockX() + direction.getVector().getX() * 30000000;
        int z = BaritoneModule.mc.player.getBlockZ() + direction.getVector().getZ() * 30000000;
        BaritoneModule.cancelEverything();
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (baritone != null && (customGoalProcess = baritone.getCustomGoalProcess()) != null) {
            customGoalProcess.setGoalAndPath((Goal)new GoalXZ(x, z));
        }
    }

    public static boolean isPathing() {
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        return baritone != null && baritone.getPathingBehavior() != null && baritone.getPathingBehavior().isPathing();
    }

    public static void gotoPos(BlockPos pos) {
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (baritone != null) {
            ICustomGoalProcess customGoalProcess = baritone.getCustomGoalProcess();
            if (customGoalProcess == null) {
                return;
            }
            customGoalProcess.setGoalAndPath((Goal)new GoalBlock(pos.getX(), pos.getY(), pos.getZ()));
        }
    }

    public static void mine(Block block) {
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (baritone != null) {
            baritone.getMineProcess().mine(new Block[]{block});
        }
    }

    public static void cancelEverything() {
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (baritone != null && baritone.getPathingBehavior() != null) {
            baritone.getPathingBehavior().cancelEverything();
        }
    }

    public static boolean isActive() {
        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (baritone != null) {
            ICustomGoalProcess customGoalProcess = baritone.getCustomGoalProcess();
            if (customGoalProcess != null && customGoalProcess.isActive()) {
                return true;
            }
            IPathingControlManager controlManager = baritone.getPathingControlManager();
            if (controlManager != null && controlManager.mostRecentInControl().isPresent()) {
                return ((IBaritoneProcess)controlManager.mostRecentInControl().get()).isActive();
            }
        }
        return false;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        BaritoneAPI.getSettings().blockReachDistance.value = Float.valueOf(this.rangeConfig.getValueFloat());
        BaritoneAPI.getSettings().allowPlace.value = this.placeConfig.getValue();
        BaritoneAPI.getSettings().allowBreak.value = this.breakConfig.getValue();
        BaritoneAPI.getSettings().allowSprint.value = this.sprintConfig.getValue();
        BaritoneAPI.getSettings().allowInventory.value = this.inventoryConfig.getValue();
        BaritoneAPI.getSettings().allowVines.value = this.vinesConfig.getValue();
        BaritoneAPI.getSettings().allowJumpAt256.value = this.jump256Config.getValue();
        BaritoneAPI.getSettings().allowWaterBucketFall.value = this.waterBucketFallConfig.getValue();
        BaritoneAPI.getSettings().allowParkour.value = this.parkourConfig.getValue();
        BaritoneAPI.getSettings().allowParkourAscend.value = this.parkourAscendConfig.getValue();
        BaritoneAPI.getSettings().allowParkourPlace.value = this.parkourPlaceConfig.getValue();
        BaritoneAPI.getSettings().allowDiagonalAscend.value = this.diagonalAscendConfig.getValue();
        BaritoneAPI.getSettings().allowDiagonalDescend.value = this.diagonalDescendConfig.getValue();
        BaritoneAPI.getSettings().allowDownward.value = this.mineDownConfig.getValue();
        BaritoneAPI.getSettings().legitMine.value = this.legitMineConfig.getValue();
        BaritoneAPI.getSettings().disconnectOnArrival.value = this.logOnArrivalConfig.getValue();
        BaritoneAPI.getSettings().freeLook.value = this.freeLookConfig.getValue();
        BaritoneAPI.getSettings().antiCheatCompatibility.value = this.antiCheatConfig.getValue();
        BaritoneAPI.getSettings().strictLiquidCheck.value = this.strictLiquidConfig.getValue();
        BaritoneAPI.getSettings().censorCoordinates.value = this.censorCoordsConfig.getValue();
        BaritoneAPI.getSettings().censorRanCommands.value = this.censorCommandsConfig.getValue();
        BaritoneAPI.getSettings().chatControl.value = this.chatControl.getValue();
        BaritoneAPI.getSettings().chatDebug.value = this.debugConfig.getValue();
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
}
