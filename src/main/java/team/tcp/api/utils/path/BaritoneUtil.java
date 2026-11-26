// 反编译来源：CFR 0.152
package team.tcp.api.utils.path;

import team.tcp.api.utils.Wrapper;
import team.tcp.mod.modules.impl.client.BaritoneModule;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.util.math.BlockPos;

public class BaritoneUtil
implements Wrapper {
    public static boolean loaded;

    public static void gotoPos(BlockPos pos) {
        if (loaded) {
            BaritoneModule.gotoPos(pos);
        }
    }

    public static void forward() {
        if (loaded) {
            BaritoneModule.forward();
        }
    }

    public static void mine(Block block) {
        if (loaded) {
            BaritoneModule.mine(block);
        }
    }

    public static boolean isPathing() {
        if (loaded) {
            return BaritoneModule.isPathing();
        }
        return false;
    }

    public static void cancelEverything() {
        if (loaded) {
            BaritoneModule.cancelEverything();
        }
    }

    public static boolean isActive() {
        if (loaded) {
            return BaritoneModule.isActive();
        }
        return false;
    }

    /**
     * 开关「Baritone 只认带前缀的指令」保护。
     *
     * <p>没装 Baritone（{@code loaded == false}）时静默忽略 —— 本方法必须在 loaded 判断之外
     * 也能被安全调用，否则没装 Baritone 的机器会 {@code NoClassDefFoundError}。
     *
     * @param guard true = 只认 {@code #c} 这种带前缀的，裸 {@code c} / {@code ?} 交给服务器
     */
    public static void applyChatPrefixGuard(boolean guard) {
        if (!loaded) {
            return;
        }
        try {
            BaritoneModule.applyChatPrefixGuard(guard);
        } catch (Throwable ignored) {
            // Baritone 版本差异不该影响客户端启动；失败时保持它自己的行为
        }
    }

    /**
     * 发送一条聊天内容，且保证不被 Baritone 当成命令消费。
     *
     * <p>Baritone 的聊天钩子在 {@code sendChatMessage} 里同步执行，只要调用期间把
     * {@code chatControl} 置 false，它就不会解析这条消息；调用完立刻还原，不影响玩家用
     * {@code #goto} 这类前缀指令。
     *
     * <p>没装 Baritone 时退化为普通发送。
     */
    public static void sendChatUnfiltered(String message) {
        if (loaded) {
            try {
                BaritoneModule.sendChatUnfiltered(message);
                return;
            } catch (Throwable ignored) {
                // 版本差异时退回普通通道
            }
        }
        if (Wrapper.mc.getNetworkHandler() != null) {
            Wrapper.mc.getNetworkHandler().sendChatMessage(message);
        }
    }

    /**
     * 每 tick 轻量校验：Baritone 在进世界/重载设置时会用 settings.txt 覆盖运行期值，
     * 于是「前缀保护」看起来打开了却没生效（业主反馈的裸 c 仍被吃掉）。
     * 这里只在值被改回去时补一次，代价是两次字段读取。
     */
    public static void ensureChatPrefixGuard() {
        if (!loaded) {
            return;
        }
        try {
            BaritoneModule.ensureChatPrefixGuard();
        } catch (Throwable ignored) {
        }
    }

    static {
        loaded = detectBaritone();
    }

    /**
     * 判断 Baritone 是否可用。
     *
     * 旧实现是扫描 {@code Package.getPackages()} 找 {@code "baritone.api"}，那**不可靠**：
     * <ol>
     *   <li>它只返回调用方 ClassLoader **已经定义过**的包，而 Fabric 的 Knot 类加载器按需定义包——
     *       若本类静态初始化时 Baritone 尚未加载任何类，就检测不到；</li>
     *   <li>{@code loaded} 只在静态初始化里判定一次，之后无法恢复：一次时序不利 =
     *       整个会话的 Baritone 功能静默失效；</li>
     *   <li>模组加载顺序不受保证，因此这是随机、难复现的故障。</li>
     * </ol>
     *
     * 改用 Fabric 官方的模组存在性查询，与类加载时序无关。
     * 注意该 jar 的 mod id 是 {@code baritone-meteor}（不是 {@code baritone}），两个都认。
     */
    private static boolean detectBaritone() {
        try {
            FabricLoader loader = FabricLoader.getInstance();
            return loader.isModLoaded("baritone-meteor") || loader.isModLoaded("baritone");
        } catch (Throwable t) {
            // FabricLoader 不可用时（例如被单独加载的测试）按"不可用"处理，而不是抛异常
            return false;
        }
    }
}

