// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/DangoMusicCompat.java
package team.tcp.mod.modules.impl.client.island;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * DangoMusic（{@code github.com/Sorihiko/DangoMusic}）灵动岛兼容层。
 *
 * <p><b>需求</b>：两个 mod 都会在屏幕顶部正中画一条灵动岛，同时出现会互相压住。
 * 业主要求「MusicMod 优先，其次才显示咱们的」：
 * <ul>
 *   <li>DangoMusic 装了、且它的 {@code DynamicIsland} 模块是开着的 → 我方灵动岛<b>整条不画</b>；</li>
 *   <li>它没装 / 岛被关掉 / 反射拿不到状态 → 回落到我方灵动岛，行为与改造前完全一致；</li>
 *   <li>DangoMusic 在场时，我方岛的高度与偏移按它的 {@code Scale}（0.6~1.6，默认 1.0）等比缩放，
 *       即「大小设置以 MusicMod 为主」，不再由我方 {@code Height} 单独说了算。</li>
 * </ul>
 *
 * <p><b>为什么不直接依赖它的类</b>：DangoMusic 是多版本多加载器（Fabric / Forge / NeoForge）
 * 的 Kotlin 工程，加编译依赖会锁死版本、还得引 Kotlin 标准库。这里全部走反射 +
 * {@code FabricLoader.isModLoaded}，零依赖、零新增设置项；任何一步反射失败都只是
 * 「当作没装」，绝不抛异常、绝不影响我方岛正常绘制。
 *
 * <p><b>反射依据</b>（DangoMusic main 分支 {@code common/core} 与 {@code common/ui}）：
 * <pre>
 *   me.sorihiko.dango.DangoMusic          MOD_ID = "dangomusic"
 *     companion object { lateinit var instance }   → Companion.getInstance()
 *     val moduleManager: ModuleManager             → getModuleManager()
 *   ModuleManager
 *     val modules: Map&lt;Category, List&lt;Module&gt;&gt;   → getModules()
 *   Module
 *     val name: String        → getName()          DynamicIsland 的 name = "DynamicIsland"
 *     var enabled: Boolean    → getEnabled()
 *   DynamicIslandModule
 *     @ModuleValue("Scale") private val scale: FloatValue  → 字段 "scale" + getValue()
 *     @EventHandler fun render(e: HudRenderEvent) { if (!enabled) return; ... }
 * </pre>
 */
public final class DangoMusicCompat {

    private static final String MOD_ID = "dangomusic";
    private static final String CORE_CLASS = "me.sorihiko.dango.DangoMusic";
    private static final String ISLAND_MODULE_NAME = "DynamicIsland";

    /** 状态探测间隔：用户在 DangoMusic 的播放器侧栏里改设置，最多半秒后生效 */
    private static final long PROBE_INTERVAL_MS = 500L;

    private static long nextProbe;
    /** 连续反射失败次数：早期启动阶段 DangoMusic 可能还没 start()，要允许后面恢复 */
    private static int consecutiveFailures;
    private static boolean islandActive;
    private static float scale = 1.0f;

    private DangoMusicCompat() {
    }

    /** 是否装了 DangoMusic（优先查 FabricLoader，再按核心类名兜底） */
    public static boolean isPresent() {
        try {
            if (FabricLoader.getInstance().isModLoaded(MOD_ID)) {
                return true;
            }
        } catch (Throwable ignored) {
            // 非 Fabric 环境 / Loader 尚未就绪，走类名兜底
        }
        try {
            Class.forName(CORE_CLASS, false, DangoMusicCompat.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * DangoMusic 的灵动岛当前是否正在显示。
     * 为真时 {@link team.tcp.mod.modules.impl.client.DynamicIsland#onRender2D} 直接返回。
     */
    public static boolean isIslandActive() {
        probe();
        return islandActive;
    }

    /**
     * DangoMusic 的 {@code Scale} 值（拿不到 / 没装时返回 1.0）。
     * 用于我方岛的高度与偏移等比缩放。
     */
    public static float scale() {
        probe();
        return scale;
    }

    /** 强制下一次调用重新探测（配置重载等场景可用） */
    public static void invalidate() {
        nextProbe = 0L;
        consecutiveFailures = 0;
    }

    // ==================== 内部：节流 + 全兜底反射 ====================

    private static void probe() {
        long now = System.currentTimeMillis();
        if (now < nextProbe) {
            return;
        }
        nextProbe = now + PROBE_INTERVAL_MS;

        // 每一步失败都回落到「它没在显示」，这样我方岛照常工作
        if (!isPresent()) {
            islandActive = false;
            scale = 1.0f;
            consecutiveFailures = 0;
            return;
        }
        try {
            Object core = coreInstance();
            if (core == null) {
                // 还没初始化完：不算故障，下次照常再探
                islandActive = false;
                scale = 1.0f;
                nextProbe = now + PROBE_INTERVAL_MS;
                return;
            }
            Object manager = core.getClass().getMethod("getModuleManager").invoke(core);
            Object modulesObj = manager.getClass().getMethod("getModules").invoke(manager);
            if (!(modulesObj instanceof Map)) {
                islandActive = false;
                scale = 1.0f;
                return;
            }
            for (Object bucket : ((Map<?, ?>) modulesObj).values()) {
                if (!(bucket instanceof Iterable)) {
                    continue;
                }
                for (Object module : (Iterable<?>) bucket) {
                    if (!ISLAND_MODULE_NAME.equalsIgnoreCase(nameOf(module))) {
                        continue;
                    }
                    consecutiveFailures = 0;
                    islandActive = enabledOf(module);
                    scale = scaleOf(module);
                    return;
                }
            }
            // 没注册 DynamicIsland 模块（版本差异）：当作没在显示
            consecutiveFailures = 0;
            islandActive = false;
            scale = 1.0f;
        } catch (Throwable t) {
            // 早期启动 / 版本差异都可能让反射暂时失败。只做退避，不永久关停，
            // 否则 DangoMusic 一迟到，整个兼容层就再也不会生效了。
            islandActive = false;
            scale = 1.0f;
            if (++consecutiveFailures >= 20) {
                nextProbe = now + 10_000L;
            }
        }
    }

    /** Kotlin companion 的 instance 在不同编译配置下可能是静态字段或 Companion.getInstance() */
    private static Object coreInstance() throws Exception {
        Class<?> cls = Class.forName(CORE_CLASS);
        // ① 直接静态字段（@JvmStatic / @JvmField 的情况）
        try {
            Field f = cls.getDeclaredField("instance");
            f.setAccessible(true);
            Object v = f.get(null);
            if (v != null) {
                return v;
            }
        } catch (Throwable ignored) {
        }
        // ② Kotlin companion object：DangoMusic.Companion.getInstance()
        try {
            Field companionField = cls.getField("Companion");
            Object companion = companionField.get(null);
            if (companion != null) {
                Method getter = companion.getClass().getMethod("getInstance");
                getter.setAccessible(true);
                return getter.invoke(companion);
            }
        } catch (Throwable ignored) {
        }
        // ③ 某些 Kotlin 构建会在宿主类上生成静态桥接
        try {
            Method getter = cls.getMethod("getInstance");
            getter.setAccessible(true);
            return getter.invoke(null);
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String nameOf(Object module) {
        // 类名兜底：万一 getName() 被混淆，至少还能靠简单类名认出来
        try {
            Object n = module.getClass().getMethod("getName").invoke(module);
            if (n != null) {
                return n.toString();
            }
        } catch (Throwable ignored) {
        }
        return module.getClass().getSimpleName();
    }

    private static boolean enabledOf(Object module) {
        // Kotlin 的 var enabled: Boolean 生成 getEnabled()；不同 Kotlin 版本也可能是 isEnabled()
        for (String getter : new String[]{"getEnabled", "isEnabled"}) {
            try {
                Object v = module.getClass().getMethod(getter).invoke(module);
                if (v instanceof Boolean) {
                    return (Boolean) v;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            Field f = module.getClass().getDeclaredField("enabled");
            f.setAccessible(true);
            Object v = f.get(module);
            return v instanceof Boolean && (Boolean) v;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 读 DynamicIslandModule 的 private val scale: FloatValue → getValue() */
    private static float scaleOf(Object module) {
        try {
            Field f = module.getClass().getDeclaredField("scale");
            f.setAccessible(true);
            Object floatValue = f.get(module);
            if (floatValue == null) {
                return 1.0f;
            }
            Object v = floatValue.getClass().getMethod("getValue").invoke(floatValue);
            if (v instanceof Number) {
                float s = ((Number) v).floatValue();
                // Scale 的合法区间是 0.6~1.6；越界值一律当 1.0，别把岛拉爆
                if (s >= 0.3f && s <= 3.0f && Float.isFinite(s)) {
                    return s;
                }
            }
        } catch (Throwable ignored) {
        }
        return 1.0f;
    }
}
