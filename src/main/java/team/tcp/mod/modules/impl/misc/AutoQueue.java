// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/misc/AutoQueue.java
package team.tcp.mod.modules.impl.misc;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.path.BaritoneUtil;
import team.tcp.api.utils.player.InventoryUtil;
import team.tcp.core.impl.CommandManager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;

/**
 * 自动答题（排队服答题机）
 *
 * <p>迁移来源：AlienV4-Modify-0.9.8 的
 * {@code dev.luminous.mod.modules.impl.misc.AutoQueue}。
 *
 * <p>工作方式：排队服会在公屏抛出选择题（形如 {@code 红石火把…… A.15 B.16 C.17}），
 * 本模块用内置的「题干关键词 → 正确答案」表定位答案，再回发对应的小写选项字母。
 *
 * <p>「是否在排队」用背包里有没有指南针（{@link Items#COMPASS}）判断 ——
 * 这正是本项目 {@code AutoReconnect} 已经在用的同一套约定。
 */
public class AutoQueue
extends Module {
    /**
     * 题干关键词 → 正确答案。
     *
     * <p>用 {@link LinkedHashMap} 而不是 {@code HashMap}：题干是**子串**匹配，
     * 遍历顺序决定了「一句话同时命中多个关键词时采用哪个答案」。
     * 插入顺序把更具体的题干（如「定位末地遗迹」）排在更宽泛的（如「定位末地」）之前，
     * 避免后者抢先命中；原 Alien 用 HashMap，顺序由哈希决定、不可控。
     */
    public static final Map<String, String> ASKS = new LinkedHashMap<>();

    static {
        ASKS.put("红石火把", "15");
        ASKS.put("猪被闪电", "僵尸猪人");
        ASKS.put("小箱子能", "27");
        ASKS.put("开服年份", "2020");
        ASKS.put("定位末地遗迹", "0");
        ASKS.put("爬行者被闪电", "高压爬行者");
        ASKS.put("大箱子能", "54");
        ASKS.put("羊驼会主动", "不会");
        ASKS.put("无限水", "3");
        ASKS.put("挖掘速度最快", "金镐");
        ASKS.put("凋灵死后", "下界之星");
        ASKS.put("苦力怕的官方", "爬行者");
        ASKS.put("南瓜的生长", "不需要");
        ASKS.put("定位末地", "0");
    }

    /** 三个选项字母，按 A→B→C 顺序找，命中即答 */
    private static final String[] CHOICES = {"A", "B", "C"};

    /** 只在排队中（背包有指南针）才答题；关掉后任何聊天消息都会尝试匹配 */
    private final BooleanSetting queueCheck = this.add(new BooleanSetting("QueueCheck", true));

    /**
     * 调试：把"看着像题目但没匹配上"的消息打到聊天里。
     *
     * <p>没有它的时候，自动答题不生效只能靠猜（是没进排队？题干没收录？包类型不对？）。
     * 打开后每一次未命中的候选题目都会原样贴出来，照抄进 {@link #ASKS} 即可。
     */
    private final BooleanSetting debug = this.add(new BooleanSetting("Debug", false));

    /**
     * 作答前缀（默认 "|"）。
     *
     * <p>裸 {@code c} 会被 Baritone 的聊天钩子当成 cancel 命令吃掉，服务器收不到作答；
     * 业主实测在聊天栏手打 {@code |c} 就能正常作答，因此默认给每条答案加 "|"，
     * 匹配仍然用纯字母 A/B/C（题干里只有字母）。
     */
    private final StringSetting answerPrefix = this.add(
        new StringSetting("AnswerPrefix", "|").setChinese("作答前缀")
    );

    /** 当前是否处于排队状态（背包里有指南针），供其它模块参考 */
    public static boolean inQueue = false;

    /** 单例引用：供 {@code AutoReconnect} 做「同一功能只允许一个实现答话」的仲裁 */
    public static AutoQueue INSTANCE;

    public AutoQueue() {
        super("AutoQueue", Module.Category.Misc);
        this.setChinese("自动答题");
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        // 就位即判定一次：业主反馈过"先进排队再开模块，结果一直判为不在排队"，
        // 根因是 inQueue 只在 tick 里更新，开启瞬间它还是 false。
        inQueue = this.inQueueNow();
    }

    @Override
    public void onDisable() {
        inQueue = false;
    }

    /** 此刻是否真的在排队（背包里有指南针）。任何线程都可以安全调用：只读客户端数据。 */
    private boolean inQueueNow() {
        return !nullCheck() && InventoryUtil.findItem(Items.COMPASS) != -1;
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        inQueue = this.inQueueNow();
    }

    @EventListener
    private void onPacketReceive(PacketEvent.Receive event) {
        if (!(event.getPacket() instanceof GameMessageS2CPacket packet) || packet.content() == null) {
            return;
        }
        String message = packet.content().getString();
        String answer = this.findAnswer(message);

        if (answer == null) {
            // 看着像选择题却没匹配上：多半是题干没收录，原样贴出来好照抄（只在调试开关打开时）
            if (this.debug.getValue() && message.contains("A.") && message.contains("B.")) {
                AutoQueue.mc.execute(() -> CommandManager.sendMessage(
                        "\u00a7e[AutoQueue] 未匹配的题目: \u00a7f" + message));
            }
            return;
        }

        // [时序修复] 把"是否在排队"的判定挪到主线程、并且放在**要作答的这一刻**再查一次。
        //
        // 原来只有 tick 里维护的 inQueue 标志，于是两种时序会哑火：
        //   ① 先进排队、之后再开模块 —— 开启瞬间标志还是 false；
        //   ② 用 ;load 之类在游戏中途加载参数，模块刚被打开而 tick 还没跑到。
        // 现在这里当场读背包，配合 onEnable 的一次判定，两种时序都不会漏。
        // 顺带这也是主线程：不再从 Netty 线程读背包，也没有聊天签名争抢问题。
        AutoQueue.mc.execute(() -> {
            if (this.queueCheck.getValue() && !this.inQueueNow()) {
                return;
            }
            // 走 BaritoneUtil 的免过滤发送：普通 sendChatMessage 会被 Baritone 的聊天钩子截走，
            // 裸 "c" 会被它当成 cancel 命令，服务器根本收不到作答（业主实机：[Baritone] c -> ok canceled）。
            BaritoneUtil.sendChatUnfiltered(this.answerPrefix.getValue() + answer);
        });
    }

    /**
     * 在题干里找命中的关键词，再在选项里找到答案文本对应的字母。
     *
     * @return 小写选项字母（如 "a"），未命中返回 {@code null}
     */
    private String findAnswer(String message) {
        for (Map.Entry<String, String> entry : ASKS.entrySet()) {
            if (!message.contains(entry.getKey())) {
                continue;
            }
            // 该关键词的答案在这条消息的选项里找不到时，继续试下一个关键词（与原实现一致）
            for (String choice : CHOICES) {
                if (message.contains(choice + "." + entry.getValue())) {
                    return choice.toLowerCase();
                }
            }
        }
        return null;
    }
}
