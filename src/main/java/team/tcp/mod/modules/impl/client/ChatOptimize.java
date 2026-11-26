// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/ChatOptimize.java
package team.tcp.mod.modules.impl.client;

import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import team.tcp.core.impl.CommandManager;
import java.awt.Color;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

/**
 * 聊天优化：把杂乱的服务器聊天整理成一眼能看清的东西。
 *
 * <h2>要解决的实际问题</h2>
 * 服务器上有各种插件与宣传机器人：
 * <ul>
 *   <li>有权限的玩家发言带一堆颜色，公屏五颜六色</li>
 *   <li>私聊宣传机器人刷紫色消息，朋友发来的话被淹没</li>
 *   <li>卖 kit / 招人 / 外挂机器人的广告反复刷屏</li>
 * </ul>
 *
 * <h2>功能</h2>
 * <ol>
 *   <li><b>颜色归一</b>：公屏玩家发言统一成默认色，只剩"谁在说话"能被一眼认出</li>
 *   <li><b>私聊独立配色</b>：私聊不走归一，但可单独指定颜色，方便一眼抓出来</li>
 *   <li><b>广告屏蔽</b>：按<b>置信度</b>打分，达到阈值才丢，避免误伤正常发言</li>
 *   <li><b>好友 / 自己 / 被 @</b> 三种可分别配色</li>
 *   <li><b>临时标记</b>：给某个名字单独配色，<b>只存在内存里</b>，重启即失效</li>
 * </ol>
 *
 * <h2>广告置信度的依据（来自业主服务器真实日志）</h2>
 * 分析 1348 条公屏消息后，真实广告呈这些特征：
 * <pre>
 *   &lt;叉歪ZZ&gt; *全场kit0.15r有满减！有多种综合搭配、补给、建筑、违禁品，都由猫娘群主亲自送货喵~ YeE
 *   来自 叉歪ZZ: 1058141820全场kit0.12有满减！接代复制、复制机代建，都由猫娘群主亲自接单喵~Swom
 *   &lt;Lotiyu的天使8&gt; DolphinBot已支持代理服务器，简单配置实现多IP分布式bot集群，支持绕过同IP限制
 *   来自 丽景荣城黑客李浩然: Lbrz-支持win Linux 安卓 osx,支持私聊、公屏黑名单,本人QQ2603549498-mRvr
 *   &lt;255个小号&gt; 土豆服务器！
 * </pre>
 * 其中最可靠的一条是：<b>广告词结尾总贴着一小段随机字符</b>（上面例子里的 YeE / Swom / mRvr）——
 * 那是机器人为了绕过服务端「重复消息」过滤而加的，正常玩家不会这么干。
 *
 * <p>打分是<b>多信号加权</b>而不是关键词一票否决：单条命中某一类只给中等分，
 * 同时命中多类才会越过默认阈值，这样"有人正常聊到 kit"不会被误杀。
 */
public class ChatOptimize
extends Module {
    public static ChatOptimize INSTANCE;

    // ==================== 颜色归一 ====================

    /** 公屏玩家发言统一成默认色（只解析得出的玩家发言，系统消息不动） */
    private final BooleanSetting normalize = this.add(new BooleanSetting("Normalize", true).setChinese("公屏颜色归一"));
    /**
     * 归一后正文用什么颜色。
     *
     * <p>[第 15 轮·修「只有 ID 变色」] 原来正文写死白色 —— 但服务端的正文里普遍夹着
     * 旧式颜色码（本服：{@code §f说情话太拗口owo §r爆出 §f1§r 个图腾。}），
     * 而 {@code §} 是<b>渲染期</b>生效的，样式里设的颜色压不过它，于是「ID 变了、正文没变」。
     * 现在正文会先剥掉 {@code §} 再上色，颜色也从写死改成可调。
     */
    private final ColorSetting bodyColor = this.add(new ColorSetting("BodyColor", new Color(255, 255, 255), () -> this.normalize.getValue()).setChinese("正文颜色"));
    /** 归一后前缀（例如 {@code [玩家]}）用什么颜色。默认压暗，好让名字一眼跳出来 */
    private final ColorSetting prefixColor = this.add(new ColorSetting("PrefixColor", new Color(150, 150, 150), () -> this.normalize.getValue()).setChinese("前缀颜色"));
    /** 私聊消息统一成这个颜色；不走归一，方便一眼抓出朋友的私聊 */
    private final ColorSetting privateColor = this.add(new ColorSetting("PrivateColor", new Color(180, 220, 255), () -> this.normalize.getValue()).setChinese("私聊颜色"));

    // ==================== 身份配色 ====================

    private final BooleanSetting identityColor = this.add(new BooleanSetting("IdentityColor", true).setChinese("身份配色"));
    private final ColorSetting friendColor = this.add(new ColorSetting("FriendColor", new Color(85, 255, 85), () -> this.identityColor.getValue()).setChinese("好友颜色"));
    private final ColorSetting selfColor = this.add(new ColorSetting("SelfColor", new Color(255, 200, 60), () -> this.identityColor.getValue()).setChinese("自己颜色"));
    private final ColorSetting mentionColor = this.add(new ColorSetting("MentionColor", new Color(255, 90, 90), () -> this.identityColor.getValue()).setChinese("被@颜色"));

    // ==================== 广告屏蔽 ====================

    private final BooleanSetting antiAd = this.add(new BooleanSetting("AntiAd", true).setChinese("广告屏蔽"));
    /** 置信度阈值（0~100）：达到才屏蔽。默认 60，宁可漏也不误伤 */
    private final SliderSetting adConfidence = this.add(new SliderSetting("AdConfidence", 60.0, 0.0, 100.0, 1.0, () -> this.antiAd.getValue()).setSuffix("%").setChinese("广告置信度"));

    // ==================== 名单屏蔽（持久化） ====================

    /**
     * 屏蔽的玩家名，逗号分隔。**随配置落盘** —— 认准一个人长期不想看，重启还要重新加就太蠢。
     * 由指令 {@code .block <名字>} 维护，不需要手改这里。
     */
    private final StringSetting blockedPlayers = this.add(new StringSetting("BlockedPlayers", "").setChinese("屏蔽玩家"));
    /**
     * 屏蔽的消息样本，用 {@code ;;} 分隔（用分号是因为消息正文里常有逗号）。
     * 匹配走<b>重合度</b>而不是精确相等 —— 见 {@link #similarity}。
     */
    private final StringSetting blockedMessages = this.add(new StringSetting("BlockedMessages", "").setChinese("屏蔽消息"));
    /** 重合度阈值（%）：达到才判定为"同一条广告" */
    private final SliderSetting msgSimilarity = this.add(new SliderSetting("MsgSimilarity", 80.0, 50.0, 100.0, 1.0).setSuffix("%").setChinese("消息重合度"));

    // ==================== 一键静音 ====================

    /** 一键屏蔽全部聊天信息（含私聊与系统消息），用于专心打架 */
    private final BooleanSetting blockAll = this.add(new BooleanSetting("BlockAll", false).setChinese("屏蔽全部信息"));

    // ==================== 临时标记（不持久化） ====================

    /**
     * 临时标记：名字 → 颜色。<b>刻意只放内存</b>，不进设置系统也不落盘，重启即失效
     * —— 业主明确要求"临时标记不存入本地"。
     */
    private final Map<String, Color> tempMarks = new HashMap<String, Color>();

    // ==================== 广告打分规则（依据真实日志） ====================

    /**
     * 公屏玩家发言的解析规则，按「最常见 → 最少见」依次尝试。
     *
     * <p>每条正则必须给出 4 个捕获组：<b>1=前缀 2=名字 3=分隔符（含其后的空白） 4=正文</b>。
     * 连前缀和分隔符都捕获，是因为改写后必须<b>原样拼回去</b>：早先的实现固定拼成
     * {@code <名字> 正文}，遇到 {@code [玩家] 名字: 正文} 这种自定义格式的服会把人家的前缀直接吞掉。
     *
     * <p><b>格式表是照着真实日志补的</b>：本服是 {@code [玩家] 名字: 正文}，
     * 而原来只有一条 {@code ^<名字> 正文$}，永远匹配不上 —— 表现就是「颜色根本没改」。
     * 换服如果还是不变色，先用 {@code .block parse <聊天原文>} 看看到底匹配上了没有。
     */
    private static final Pattern[] PUBLIC_CHAT = {
        // 原版 / 大多数插件：<名字> 正文
        Pattern.compile("^(<)([^<>]{1,32})(>\\s*)(.*)$", Pattern.DOTALL),
        // 带称号前缀：[玩家] 名字: 正文（本服就是这个）
        Pattern.compile("^((?:\\[[^\\]]{1,16}\\]\\s*)+)([^:：»>]{1,32}?)([:：»>]\\s*)(.*)$", Pattern.DOTALL),
        // 无前缀：名字: 正文。只认 ASCII 名字，避免把「12:34 公告」这类系统消息误判成玩家发言
        Pattern.compile("^()([A-Za-z0-9_]{3,16})([:：»>]\\s*)(.*)$", Pattern.DOTALL)
    };
    /**
     * 服务器私聊格式："来自 玩家名: 正文"。
     *
     * <p>同时接受英文 {@code from}：本模块重写私聊时会用
     * {@code TranslationDict.tr("from ", "来自 ")} 重建这条消息，而 Mixin 里
     * {@code @ModifyVariable}（改写）与 {@code @Inject}（屏蔽）都在 HEAD，
     * 两者先后并不保证 —— 一旦改写先跑，屏蔽那一侧拿到的就是**重建后**的文本。
     * 两种前缀都认，才不会因为语言或注入顺序而静默失效。
     */
    private static final Pattern PRIVATE_CHAT = Pattern.compile("^(?:来自|from) ([^:]{1,32}):[ ]?(.*)$", Pattern.DOTALL);
    /**
     * 旧式颜色码：{@code §} 加一个字符（{@code §c} / {@code §r} / {@code §l} …）。
     *
     * <p>为什么必须剥掉：{@code §} 是在<b>文本渲染</b>时被解析的，优先级高于我们写在
     * {@code Style} 里的颜色 —— 只要正文里还留着它，我们设的颜色就永远是白设。
     * 这正是业主报的「聊天优化只把 ID 颜色改了，聊天信息颜色没改」。
     */
    private static final Pattern LEGACY_COLOR = Pattern.compile("§.");
    /** 长数字串：QQ 号 / 群号，真实的都是 6~12 位 */
    private static final Pattern LONG_DIGITS = Pattern.compile("\\d{6,12}");
    /** 价格表述：0.15r / 0.12 / 一盒 / 满减 */
    private static final Pattern PRICE = Pattern.compile("\\d+(?:\\.\\d+)?\\s*(?:r|R|元|块|一盒|/盒)");
    // 注意：**刻意不把"结尾随机短串"当作广告特征**。
    // 虽然本服务器的广告确实总带着它（YeE / Swom / mRvr），但业主指出那是很多人
    // 用来绕过服务端聊天过滤/显示的通用手段，正常玩家也在用 —— 拿它打分会造成大面积误伤。
    private static final Pattern URL = Pattern.compile("(?i)(https?://|www\\.|\\.com|\\.cn|\\.net|\\b\\d{1,3}(?:\\.\\d{1,3}){3}\\b)");

    /** 每一类的权重。目的是"同时命中多类才越线"，而不是单词否决 */
    private static final String[][] RULES = {
        // 联系方式（最强信号）
        {"q群", "50"}, {"Q群", "50"}, {"加q", "50"}, {"加Q", "50"}, {"qq", "40"}, {"QQ", "40"},
        {"微信", "45"}, {"vx", "40"}, {"VX", "40"}, {"v信", "40"},
        // 外挂 / 机器人软件
        {"自动机器人", "45"}, {"宣传bot", "45"}, {"宣传BOT", "45"}, {"多IP", "45"}, {"绕过同IP", "50"},
        {"24H宣传", "45"}, {"24小时宣传", "45"}, {"性能占用低", "35"}, {"可拉珍珠", "35"},
        {"支持win", "40"}, {"支持Win", "40"}, {"安卓", "20"}, {"osx", "30"},
        // 交易 / 服务
        {"全场kit", "45"}, {"满减", "40"}, {"接单", "35"}, {"代建", "40"}, {"代复制", "45"},
        {"复制机", "40"}, {"送货", "30"}, {"小卖部", "35"}, {"低价物资", "45"}, {"出售", "25"},
        {"收购", "25"}, {"一盒", "30"}, {"kit", "20"}, {"Kit", "20"}, {"违禁品", "35"},
        {"公益空投", "40"}, {"空投物资", "35"},
        // 招人
        {"招人", "25"}, {"招cpvp", "45"}, {"招CPVP", "45"}, {"招后勤", "40"}, {"招萌新", "40"},
        {"组织Q群", "50"}, {"招宣传", "35"},
        // 服务端 / 开服宣传
        {"开服", "25"}, {"进服", "25"}, {"腐竹", "20"}, {"福利", "15"},
        // 黑名单 / 破解类
        {"黑名单", "30"}, {"破解", "30"}, {"成品", "15"},
    };

    public ChatOptimize() {
        super("ChatOptimize", Module.Category.Client);
        this.setChinese("聊天优化");
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        // 临时标记明确"重启就没了"，但关模块也应该清掉，语义才一致
        this.tempMarks.clear();
    }

    // ==================== 临时标记 API（供指令调用） ====================

    public void addTempMark(String name, Color color) {
        this.tempMarks.put(name, color);
    }

    public boolean removeTempMark(String name) {
        return this.tempMarks.remove(name) != null;
    }

    public void clearTempMarks() {
        this.tempMarks.clear();
    }

    public Map<String, Color> getTempMarks() {
        return this.tempMarks;
    }

    // ==================== 给 Mixin 调用的入口 ====================

    /** 当前玩家的名字；不在世界里返回 null */
    private static String selfName() {
        return (INSTANCE == null || mc.player == null) ? null : mc.player.getName().getString();
    }

    /** 模块是否正在工作（Mixin 静态调用，必须自己判空与开关） */
    private static boolean active() {
        return INSTANCE != null && INSTANCE.isOn();
    }

    /**
     * 是否丢弃这条消息。由 {@code MixinChatHud} 在进入聊天栏之前调用。
     *
     * @return true 表示屏蔽
     */
    public static boolean shouldBlock(Text message) {
        if (!active() || message == null) {
            return false;
        }
        ChatOptimize self = INSTANCE;
        if (self.blockAll.getValue()) {
            return true;
        }
        // 同样先剥 §：广告词里常把颜色码夹在关键词中间（全场§fkit），不剥就永远匹配不上
        String plain = stripLegacy(message.getString());
        if (plain == null) {
            return false;
        }
        // 手动屏蔽优先于一切：既然业主点名了，就不再讲置信度
        if (self.isBlockedSender(plain) || self.matchesBlockedMessage(plain)) {
            return true;
        }
        // [业主补充] 广告自动识别**只作用于私聊**，公屏一律不自动拦。
        // 理由：公屏上"kit / 群号 / 组队"这类词在正常聊天里也常见，而且为绕过服务端过滤
        // 而加随机后缀的做法在公屏上相当普遍 —— 自动识别放在公屏上误伤率过高。
        // 公屏要屏蔽就用显式名单（.block <玩家名> / .block msg <文本>），那是业主点名要拦的。
        if (!self.antiAd.getValue() || !PRIVATE_CHAT.matcher(plain).matches()) {
            return false;
        }
        return self.adScore(plain) >= self.adConfidence.getValue();
    }

    /**
     * 重写这条消息的颜色。由 {@code MixinChatHud} 的 {@code @ModifyVariable} 调用。
     *
     * @return 改写后的 Text；不需要改动时原样返回
     */
    public static Text rewrite(Text message) {
        if (!active() || message == null) {
            return message;
        }
        try {
            return INSTANCE.applyColors(message);
        }
        catch (Throwable t) {
            // 聊天改写绝不能让游戏崩，出任何意外都原样放行
            return message;
        }
    }

    // ==================== 颜色改写 ====================

    private Text applyColors(Text message) {
        // 先剥 § 再解析：理由见 stripLegacy 的注释（不剥的话我们的颜色压不过旧式颜色码）
        String plain = stripLegacy(message.getString());
        if (plain == null || plain.isEmpty()) {
            return message;
        }
        String selfName = selfName();
        if (selfName == null) {
            return message;
        }

        // 私聊：整体改成"私聊颜色"，并把发送者按身份着色
        Matcher priv = PRIVATE_CHAT.matcher(plain);
        if (priv.matches()) {
            String sender = priv.group(1).trim();
            String body = priv.group(2);
            if (!this.identityColor.getValue() && !this.normalize.getValue()) {
                return message;
            }
            MutableText out = Text.literal(TranslationDict.tr("from ", "来自 ") + " ").setStyle(Style.EMPTY.withColor(this.prefixColor.getValue().getRGB()));
            Color senderColor = this.colorOf(sender, this.privateColor.getValue());
            out.append(Text.literal(sender).setStyle(Style.EMPTY.withColor(senderColor.getRGB())));
            out.append(Text.literal(": " + body).setStyle(Style.EMPTY.withColor(this.privateColor.getValue().getRGB())));
            return out;
        }

        // 公屏玩家发言：格式随服务器而变，交给 PUBLIC_CHAT 逐条试，命中后原样拼回前缀与分隔符
        PublicMatch pub = parsePublic(plain);
        if (pub != null) {
            String sender = pub.name;
            String body = pub.body;
            Color nameColor = this.identityColor.getValue() ? this.colorOf(sender, null) : null;
            if (nameColor == null && !this.normalize.getValue()) {
                return message;
            }
            // 前缀：归一开启时压暗成 PrefixColor —— 它原来是"照 § 码原样渲染"的，
            // 而 § 已经在上一步被剥掉，所以这里必须自己给一个颜色，否则它会掉回默认白，
            // 整行就又"花"回去了。压暗之后「谁在说话」才是整行唯一的亮点。
            MutableText out = Text.literal(pub.prefix).setStyle(Style.EMPTY.withColor(
                    this.normalize.getValue() ? this.prefixColor.getValue().getRGB() : 0xFFFFFF));
            out.append(nameColor == null
                ? Text.literal(sender).setStyle(Style.EMPTY.withColor(0xFFFFFF))
                : Text.literal(sender).setStyle(Style.EMPTY.withColor(nameColor.getRGB())));
            out.append(Text.literal(pub.separator).setStyle(Style.EMPTY.withColor(
                    this.normalize.getValue() ? this.prefixColor.getValue().getRGB() : 0xFFFFFF)));
            // 正文：归一开启时统一成 BodyColor（§ 已剥掉，所以这次真的能生效）
            boolean mention = this.identityColor.getValue() && body.contains(selfName);
            if (mention) {
                // 聊天刷屏时只靠颜色很容易漏看，同步丢一张卡片到灵动岛
                DynamicIsland.notifyMention(sender, body);
                out.append(Text.literal(body).setStyle(Style.EMPTY.withColor(this.mentionColor.getValue().getRGB())));
            } else if (this.normalize.getValue()) {
                out.append(Text.literal(body).setStyle(Style.EMPTY.withColor(this.bodyColor.getValue().getRGB())));
            } else {
                out.append(Text.literal(body));
            }
            return out;
        }

        return message;
    }

    /**
     * 决定一个名字用什么颜色。优先级：
     * 临时标记 &gt; 自己 &gt; 好友 &gt; 兜底色。
     *
     * @param fallback 都不是时返回的颜色；传 null 表示"不特别着色"
     */
    private Color colorOf(String name, Color fallback) {
        Color mark = this.tempMarks.get(name);
        if (mark != null) {
            return mark;
        }
        if (!this.identityColor.getValue()) {
            return fallback;
        }
        String selfName = selfName();
        if (selfName != null && selfName.equals(name)) {
            return this.selfColor.getValue();
        }
        if (tcp.FRIEND != null && tcp.FRIEND.isFriend(name)) {
            return this.friendColor.getValue();
        }
        return fallback;
    }

    // ==================== 广告置信度打分 ====================

    /**
     * 给一条消息打广告置信度（0~100）。
     *
     * <p>设计原则：<b>多信号累加、不单词否决</b>。单命中一类通常只有 20~50 分，
     * 达不到默认阈值 60；只有"联系方式 + 交易词"或"外挂词 + 随机尾巴"这类组合才会越线。
     */
    public int adScore(String plain) {
        if (plain == null || plain.isEmpty()) {
            return 0;
        }
        int score = 0;
        int hits = 0;

        for (String[] rule : RULES) {
            if (plain.contains(rule[0])) {
                score += Integer.parseInt(rule[1]);
                hits++;
            }
        }

        // 长数字串（QQ / 群号）：单独命中就给高分，因为正常聊天很少出现 6~12 位连续数字
        int digits = 0;
        Matcher dm = LONG_DIGITS.matcher(plain);
        while (dm.find()) {
            digits++;
        }
        if (digits > 0) {
            score += digits >= 2 ? 55 : 40;
            hits++;
        }

        // 价格表述
        if (PRICE.matcher(plain).find()) {
            score += 30;
            hits++;
        }

        // 网址 / IP
        if (URL.matcher(plain).find()) {
            score += 45;
            hits++;
        }

        // 多条广告特征同时出现时递增加权（正常聊天几乎不可能同时命中多类）
        if (hits >= 3) {
            score += 20;
        }
        else if (hits >= 2) {
            score += 10;
        }

        return Math.min(score, 100);
    }

    /**
     * 去掉旧式颜色码。
     *
     * <p>解析与上色<b>都用剥过的字符串</b>：否则颜色码会渗进正则的捕获组里
     * （例如名字被抓成 {@code §bBULLWW§f}），我们设的颜色照样压不过它。
     * 剥完再拼回去的部分全是我们自己给的颜色，观感才可控。
     */
    public static String stripLegacy(String text) {
        if (text == null || text.isEmpty() || text.indexOf('§') < 0) {
            return text;
        }
        String out = LEGACY_COLOR.matcher(text).replaceAll("");
        // 结尾只有一个孤零零的 § 时上面的正则会漏掉，单独补一刀
        return out.endsWith("§") ? out.substring(0, out.length() - 1) : out;
    }

    // ==================== 屏蔽名单的实现 ====================

    /** 这条消息的发送者是否在屏蔽名单里（公屏与私聊都认） */
    private boolean isBlockedSender(String plain) {
        String sender = extractSender(plain);
        if (sender == null || sender.isEmpty()) {
            return false;
        }
        for (String name : splitList(this.blockedPlayers.getValue(), ",")) {
            if (name.equalsIgnoreCase(sender)) {
                return true;
            }
        }
        return false;
    }

    /** 从任意格式的聊天里取出发送者名字；取不到返回 null */
    public static String extractSender(String plain) {
        if (plain == null) {
            return null;
        }
        // 以前这里只试一条 <名字> 规则，现在统一走 parsePublic，免得两处规则表走偏
        PublicMatch pub = parsePublic(plain);
        if (pub != null) {
            return pub.name;
        }
        Matcher priv = PRIVATE_CHAT.matcher(plain);
        if (priv.matches()) {
            return priv.group(1).trim();
        }
        return null;
    }

    /** 与已记录的任意一条屏蔽样本重合度达标即算命中 */
    private boolean matchesBlockedMessage(String plain) {
        double threshold = this.msgSimilarity.getValue() / 100.0;
        for (String sample : splitList(this.blockedMessages.getValue(), ";;")) {
            if (sample.isEmpty()) {
                continue;
            }
            if (plain.equals(sample) || similarity(plain, sample) >= threshold) {
                return true;
            }
        }
        return false;
    }

    /**
     * 两条消息的重合度（0.0~1.0）。
     *
     * <p>用<b>归一化编辑距离</b>：{@code 1 - 编辑距离 / 较长者长度}。
     *
     * <p>【为什么不用精确相等】宣传机器人为了绕过服务端的「重复消息」过滤，
     * 会在正文后面随机缀几个字符 —— 同一句广告每次都不完全相同。用重合度就能识别成同一条：
     * 正文占绝大多数、只差末尾 3~4 个字符时，重合度通常 &gt; 0.85，而两条不同的正常发言
     * 通常 &lt; 0.5，区分度足够。
     *
     * <p>为避免 O(n²) 拖慢每一条聊天，超过 {@link #MAX_COMPARE_LEN} 的部分截断。
     */
    public static double similarity(String a, String b) {
        if (a == null || b == null) {
            return 0.0;
        }
        int lenA = Math.min(a.length(), MAX_COMPARE_LEN);
        int lenB = Math.min(b.length(), MAX_COMPARE_LEN);
        if (lenA == 0 || lenB == 0) {
            return 0.0;
        }
        int max = Math.max(lenA, lenB);
        // 长度差已经超过允许的编辑距离时直接判不相似，省掉整张表
        if (max - Math.min(lenA, lenB) > max * (1.0 - 0.5)) {
            return 0.0;
        }
        int[] prev = new int[lenB + 1];
        int[] cur = new int[lenB + 1];
        for (int j = 0; j <= lenB; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= lenA; i++) {
            cur[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= lenB; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] swap = prev;
            prev = cur;
            cur = swap;
        }
        return 1.0 - (double)prev[lenB] / (double)max;
    }

    private static java.util.List<String> splitList(String raw, String sep) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String part : raw.split(Pattern.quote(sep))) {
            String s = part.trim();
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }

    private static String joinList(java.util.Collection<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) {
                sb.append(sep);
            }
            sb.append(s);
        }
        return sb.toString();
    }

    // ==================== 名单增删（供指令调用） ====================

    /** @return 是否新增成功（已存在返回 false） */
    public boolean addBlockedPlayer(String name) {
        java.util.List<String> list = splitList(this.blockedPlayers.getValue(), ",");
        for (String s : list) {
            if (s.equalsIgnoreCase(name)) {
                return false;
            }
        }
        list.add(name);
        this.blockedPlayers.setValue(joinList(list, ","));
        return true;
    }

    public boolean removeBlockedPlayer(String name) {
        java.util.List<String> list = splitList(this.blockedPlayers.getValue(), ",");
        boolean removed = list.removeIf(s -> s.equalsIgnoreCase(name));
        if (removed) {
            this.blockedPlayers.setValue(joinList(list, ","));
        }
        return removed;
    }

    public boolean addBlockedMessage(String text) {
        java.util.List<String> list = splitList(this.blockedMessages.getValue(), ";;");
        // 加了";;"是因为分隔符不能出现在样本里
        if (text.contains(";;")) {
            return false;
        }
        list.add(text);
        this.blockedMessages.setValue(joinList(list, ";;"));
        return true;
    }

    public boolean removeBlockedMessage(String text) {
        java.util.List<String> list = splitList(this.blockedMessages.getValue(), ";;");
        boolean removed = list.removeIf(s -> s.equals(text) || similarity(s, text) >= 0.9);
        if (removed) {
            this.blockedMessages.setValue(joinList(list, ";;"));
        }
        return removed;
    }

    public java.util.List<String> blockedPlayerList() {
        return splitList(this.blockedPlayers.getValue(), ",");
    }

    public java.util.List<String> blockedMessageList() {
        return splitList(this.blockedMessages.getValue(), ";;");
    }

    public void clearBlocked() {
        this.blockedPlayers.setValue("");
        this.blockedMessages.setValue("");
    }

    private static final int MAX_COMPARE_LEN = 200;

    @Override
    public String getInfo() {
        if (this.blockAll.getValue()) {
            return TranslationDict.tr("BlockAll", "全屏蔽");
        }
        if (!this.tempMarks.isEmpty()) {
            return this.tempMarks.size() + TranslationDict.tr(" marks", " 标记");
        }
        return this.antiAd.getValue() ? this.adConfidence.getValueInt() + "%" : null;
    }

    /** 公屏解析结果。前缀 / 名字 / 分隔符 / 正文分开存，改写时按原样拼回。 */
    public static final class PublicMatch {
        public final String prefix;
        public final String name;
        public final String separator;
        public final String body;
        /** 命中的规则序号，从 0 开始；给 {@code .block parse} 回显用 */
        public final int rule;

        PublicMatch(String prefix, String name, String separator, String body, int rule) {
            this.prefix = prefix;
            this.name = name;
            this.separator = separator;
            this.body = body;
            this.rule = rule;
        }
    }

    /**
     * 逐条尝试公屏格式，返回第一条命中的解析结果；都不中返回 null。
     *
     * <p>改写与 {@code .block parse} 共用这一份逻辑 —— 两处各写一套正则迟早会走偏。
     */
    public static PublicMatch parsePublic(String plain) {
        if (plain == null || plain.isEmpty()) {
            return null;
        }
        for (int i = 0; i < PUBLIC_CHAT.length; ++i) {
            Matcher matcher = PUBLIC_CHAT[i].matcher(plain);
            if (matcher.matches()) {
                return new PublicMatch(matcher.group(1), matcher.group(2).trim(), matcher.group(3), matcher.group(4), i);
            }
        }
        return null;
    }

    /** 指令回显用：当前认定的"自己名字"，拿不到返回 null */
    public static String selfNamePublic() {
        return selfName();
    }

    /** 指令回显用：这个名字会被判成什么颜色；返回 0 表示"不特别着色" */
    public int colorOfPublic(String name) {
        Color color = this.colorOf(name, null);
        return color == null ? 0 : color.getRGB();
    }

    /** 指令回显单条打分结果，供业主按实际效果调阈值 */
    public static int scoreOf(String plain) {
        return INSTANCE == null ? 0 : INSTANCE.adScore(plain);
    }

    /** 指令列出标记时用的快照（复制一份，避免指令线程遍历时被改） */
    public static Map<String, Color> marksSnapshot() {
        return INSTANCE == null ? new HashMap<String, Color>() : new HashMap<String, Color>(INSTANCE.tempMarks);
    }

    /** 指令回显当前阈值，形如 "阈值 60%" */
    public String adConfidencePublic() {
        return TranslationDict.tr("threshold ", "阈值 ") + this.adConfidence.getValueInt() + "%";
    }

    /** 指令回显消息重合度阈值 */
    public String similarityThresholdPublic() {
        return TranslationDict.tr("similarity ", "重合度 ") + this.msgSimilarity.getValueInt() + "%";
    }
}
