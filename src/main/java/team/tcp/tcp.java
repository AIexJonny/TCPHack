package team.tcp;

import team.tcp.api.events.eventbus.EventBus;
import team.tcp.api.events.impl.InitEvent;
import team.tcp.api.utils.player.InventoryCursorGuard;
import team.tcp.api.utils.player.InventorySwapWatchdog;
import team.tcp.api.utils.player.SyncTrace;
import team.tcp.core.impl.BlurManager;
import team.tcp.core.impl.BreakManager;
import team.tcp.core.impl.CleanerManager;
import team.tcp.core.impl.CommandManager;
import team.tcp.core.impl.ConfigManager;
import team.tcp.core.impl.FPSManager;
import team.tcp.core.impl.FriendManager;
import team.tcp.core.impl.HoleManager;
import team.tcp.core.impl.KitConfigManager;
import team.tcp.core.impl.ModuleManager;
import team.tcp.core.impl.PlayerManager;
import team.tcp.core.impl.PopManager;
import team.tcp.core.impl.RotationManager;
import team.tcp.core.impl.ServerManager;
import team.tcp.core.impl.ShaderManager;
import team.tcp.core.impl.ThreadManager;
import team.tcp.core.impl.TimerManager;
import team.tcp.core.impl.TradeManager;
import team.tcp.core.impl.XrayManager;
import team.tcp.mod.modules.impl.client.ClientSetting;
import java.io.File;
import java.lang.invoke.MethodHandles;
import net.fabricmc.api.ModInitializer;
import net.minecraft.client.MinecraftClient;

public class tcp implements ModInitializer {
    public static String NAME = "TCP Client";
    public static String VERSION = "1.3";
    public static String CONFIG_DIR = "tcp";
    public static final EventBus EVENT_BUS = new EventBus();
    public static HoleManager HOLE;
    public static PlayerManager PLAYER;
    public static TradeManager TRADE;
    public static CleanerManager CLEANER;
    public static XrayManager XRAY;
    public static ModuleManager MODULE;
    public static CommandManager COMMAND;
    public static ConfigManager CONFIG;
    public static KitConfigManager KIT_CONFIG;
    public static RotationManager ROTATION;
    public static BreakManager BREAK;
    public static PopManager POP;
    public static FriendManager FRIEND;
    public static TimerManager TIMER;
    public static ShaderManager SHADER;
    public static BlurManager BLUR;
    public static FPSManager FPS;
    public static ServerManager SERVER;
    public static ThreadManager THREAD;
    public static boolean loaded;
    public static long initTime;

    public static String getPrefix() {
        return ClientSetting.INSTANCE.prefix.getValue();
    }

    public static void save() {
        CONFIG.save();
        // 快捷键独立保存：即使处于云参模式（CONFIG.save() 被拦截），
        // key.txt 也应当落盘——它本来就是"本地优先"的文件。
        CONFIG.saveKeys();
        // 共享密钥同样独立落盘：云参模式下 CONFIG.save() 会被拦截，
        // 但 sharekeys.txt 本来就是「本地优先」的文件，不能跟着被拦掉
        CONFIG.saveShareKeys();
        if (KIT_CONFIG != null) {
            KIT_CONFIG.save();
        }
        CLEANER.save();
        FRIEND.save();
        XRAY.save();
        TRADE.save();
        System.out.println("[tcp Client] Saved");
    }

    private void register() {
        EVENT_BUS.registerLambdaFactory((lookupInMethod, klass) -> (MethodHandles.Lookup)lookupInMethod.invoke(null, klass, MethodHandles.lookup()));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (loaded) {
                tcp.save();
            }
        }));
    }

    public void onInitialize() {
        this.register();
        MODULE = new ModuleManager();
        CONFIG = new ConfigManager();
        // 授权流程必须早于 CONFIG.load()：云参要先落到 settings 里，
        // 否则会被本地 options.txt 覆盖掉。
        // 用异步版本并只等 800ms：服务器不可达时不再让游戏白屏卡住数秒，
        // 没跑完的部分交给 AuthTickHandler 在 tick 上继续处理。
        KIT_CONFIG = new KitConfigManager();
        HOLE = new HoleManager();
        COMMAND = new CommandManager();
        // 原版 /tcp：和 ;tcp 共用 AuthHelp 的中文帮助文案
        FRIEND = new FriendManager();
        XRAY = new XrayManager();
        CLEANER = new CleanerManager();
        TRADE = new TradeManager();
        ROTATION = new RotationManager();
        BREAK = new BreakManager();
        PLAYER = new PlayerManager();
        POP = new PopManager();
        TIMER = new TimerManager();
        SHADER = new ShaderManager();
        BLUR = new BlurManager();
        FPS = new FPSManager();
        SERVER = new ServerManager();
        CONFIG.load();
        // 配置读盘走的是 setValueWithoutTask()，不会触发设置项的 injectTask，
        // 所以这里按读到的值把 Baritone 前缀保护再同步一次（默认开的项必须真的生效）
        if (ClientSetting.INSTANCE != null) {
            ClientSetting.INSTANCE.syncBaritoneGuard();
        }
        THREAD = new ThreadManager();
        // 在客户端 tick 上检查授权状态：未授权时弹出游戏内验证界面。
        // 用 tick 而不是启动期直接开界面，是因为那时窗口与主菜单还没就绪。
        // 背包鬼手自愈：探测 PickFromInventory 发包在本服是否真的生效
        EVENT_BUS.subscribe(InventorySwapWatchdog.INSTANCE);
        EVENT_BUS.subscribe(InventoryCursorGuard.INSTANCE);
        // 同步诊断：服务端下发位置纠正（回弹）时把最近发包落盘，靠 AntiCheat 的「同步调试」开关启用
        EVENT_BUS.subscribe(SyncTrace.INSTANCE);

        initTime = System.currentTimeMillis();
        loaded = true;
        EVENT_BUS.post(new InitEvent());
        File folder = new File(MinecraftClient.getInstance().runDirectory.getPath() + File.separator + CONFIG_DIR + File.separator + "cfg");
        if (!folder.exists()) {
            folder.mkdirs();
        }
    }

    static {
        loaded = false;
    }
}

