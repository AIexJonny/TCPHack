// F:/TCPHack/src/main/java/team/tcp/mod/commands/impl/BlockCommand.java
package team.tcp.mod.commands.impl;

import team.tcp.api.utils.TranslationDict;
import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.impl.client.ChatOptimize;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * {@code .block} —— 管理聊天优化的<b>屏蔽名单</b>。
 *
 * <p>两类名单，都随配置<b>保存</b>（区别于 {@code .mark} 的临时标记）：
 * <ul>
 *   <li><b>屏蔽玩家</b>：按名字，公屏与私聊都拦</li>
 *   <li><b>屏蔽消息</b>：按<b>重合度</b>匹配，不是精确相等 —— 宣传机器人会在正文后随机加几个字符
 *       来绕过服务端的重复消息过滤，精确匹配抓不到它。重合度阈值见设置里的「消息重合度」</li>
 * </ul>
 *
 * <p>子命令：
 * <pre>
 *   .block &lt;玩家名&gt;        屏蔽该玩家
 *   .block del &lt;玩家名&gt;    取消屏蔽该玩家
 *   .block msg &lt;文本&gt;      屏蔽与该文本重合度达标的消息
 *   .block delmsg &lt;文本&gt;    取消这条消息屏蔽
 *   .block list             查看两类名单
 *   .block clear            清空全部
 *   .block sim &lt;a&gt; | &lt;b&gt;   比较两段文本的重合度，方便调阈值
 * </pre>
 */
public class BlockCommand
extends Command {

    public BlockCommand() {
        super("block", " <玩家名> | del <玩家名> | msg <文本> | delmsg <文本> | list | clear | sim <a> | <b> | parse <聊天原文>");
    }

    @Override
    public void runCommand(String[] parameters) {
        ChatOptimize chat = ChatOptimize.INSTANCE;
        if (chat == null) {
            this.sendChatMessage("\u00a7c" + TranslationDict.tr("[ChatOptimize] Module not registered", "[聊天优化] 模块尚未注册"));
            return;
        }
        if (parameters == null || parameters.length == 0) {
            this.sendUsage();
            return;
        }
        String sub = parameters[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> this.listAll(chat);
            case "clear" -> {
                chat.clearBlocked();
                this.sendChatMessage("\u00a7a" + TranslationDict.tr("[ChatOptimize] Block lists cleared", "[聊天优化] 屏蔽名单已清空"));
            }
            case "del", "remove" -> {
                if (parameters.length < 2) {
                    this.sendUsage();
                    return;
                }
                String name = parameters[1].trim();
                this.sendChatMessage(chat.removeBlockedPlayer(name)
                    ? "\u00a7a" + TranslationDict.tr("[ChatOptimize] Player unblocked: ", "[聊天优化] 已取消屏蔽玩家：") + "\u00a7f" + name
                    : "\u00a7c" + TranslationDict.tr("[ChatOptimize] Not blocked: ", "[聊天优化] 不在屏蔽列表里：") + name);
            }
            case "msg", "message" -> {
                if (parameters.length < 2) {
                    this.sendUsage();
                    return;
                }
                String text = String.join(" ", Arrays.copyOfRange(parameters, 1, parameters.length)).trim();
                if (!chat.addBlockedMessage(text)) {
                    this.sendChatMessage("\u00a7c" + TranslationDict.tr("[ChatOptimize] Cannot add (text contains the \";;\" separator)", "[聊天优化] 无法添加（文本里含有 \";;\" 分隔符）"));
                    return;
                }
                this.sendChatMessage("\u00a7a" + TranslationDict.tr("[ChatOptimize] Message blocked (matched by similarity)", "[聊天优化] 已屏蔽该消息（按重合度匹配）"));
                this.sendChatMessage("\u00a77" + TranslationDict.tr("  threshold: ", "  当前阈值：") + "\u00a7f" + chat.similarityThresholdPublic());
            }
            case "delmsg" -> {
                if (parameters.length < 2) {
                    this.sendUsage();
                    return;
                }
                String text = String.join(" ", Arrays.copyOfRange(parameters, 1, parameters.length)).trim();
                this.sendChatMessage(chat.removeBlockedMessage(text)
                    ? "\u00a7a" + TranslationDict.tr("[ChatOptimize] Message unblocked", "[聊天优化] 已取消该消息屏蔽")
                    : "\u00a7c" + TranslationDict.tr("[ChatOptimize] No matching blocked message", "[聊天优化] 没有与之匹配的屏蔽样本"));
            }
            case "sim" -> {
                int bar = -1;
                for (int i = 0; i < parameters.length; i++) {
                    if ("|".equals(parameters[i])) {
                        bar = i;
                        break;
                    }
                }
                if (bar < 1 || bar >= parameters.length - 1) {
                    this.sendUsage();
                    return;
                }
                String a = String.join(" ", Arrays.copyOfRange(parameters, 1, bar));
                String b = String.join(" ", Arrays.copyOfRange(parameters, bar + 1, parameters.length));
                double sim = ChatOptimize.similarity(a, b);
                this.sendChatMessage("\u00a7a" + TranslationDict.tr("[ChatOptimize] Similarity = ", "[聊天优化] 重合度 = ")
                    + "\u00a7f" + String.format("%.1f%%", sim * 100.0)
                    + "\u00a77 / " + chat.similarityThresholdPublic());
            }
            case "parse" -> {
                if (parameters.length < 2) {
                    this.sendUsage();
                    return;
                }
                this.parse(chat, String.join(" ", Arrays.copyOfRange(parameters, 1, parameters.length)));
            }
            default -> {
                String name = parameters[0].trim();
                if (name.isEmpty()) {
                    this.sendUsage();
                    return;
                }
                this.sendChatMessage(chat.addBlockedPlayer(name)
                    ? "\u00a7a" + TranslationDict.tr("[ChatOptimize] Player blocked: ", "[聊天优化] 已屏蔽玩家：") + "\u00a7f" + name
                    : "\u00a7e" + TranslationDict.tr("[ChatOptimize] Already blocked: ", "[聊天优化] 该玩家已在屏蔽列表：") + name);
            }
        }
    }

    /**
     * {@code .block parse <聊天原文>} —— 把一行聊天原文按改写逻辑跑一遍并回显解析结果。
     *
     * <p>做这个子命令的原因很实际：聊天格式是<b>随服务器变的</b>，颜色没生效时
     * 光看画面根本分不清是「格式没匹配上」「模块没开」还是「Mixin 没注入」。
     * 把中间结果摊开，一次就能定位。输入里可以用 {@code &} 代替 {@code §}。
     */
    private void parse(ChatOptimize chat, String text) {
        String raw = text.replace('&', '\u00a7');
        this.sendChatMessage("\u00a77[聊天优化] 原文：\u00a7f" + raw);
        ChatOptimize.PublicMatch pub = ChatOptimize.parsePublic(raw);
        if (pub == null) {
            this.sendChatMessage("\u00a7c  公屏规则：未命中（这条不会被改色）");
            this.sendChatMessage("\u00a77  已内置：\u00a7f<名字> 正文\u00a77 / \u00a7f[称号] 名字: 正文\u00a77 / \u00a7f名字: 正文");
            return;
        }
        this.sendChatMessage("\u00a7a  公屏规则 #" + (pub.rule + 1) + " 命中");
        this.sendChatMessage("\u00a77  前缀=\u00a7f" + pub.prefix + "\u00a77 名字=\u00a7f" + pub.name + "\u00a77 分隔符=\u00a7f" + pub.separator);
        this.sendChatMessage("\u00a77  正文=\u00a7f" + pub.body);
        int nameColor = chat.colorOfPublic(pub.name);
        this.sendChatMessage("\u00a77  名字着色=\u00a7f" + (nameColor == 0 ? "不特别着色" : String.format("#%06X", nameColor & 0xFFFFFF)));
        String self = ChatOptimize.selfNamePublic();
        this.sendChatMessage("\u00a77  自己的名字=\u00a7f" + (self == null ? "未知（没进世界）" : self)
            + "\u00a77  被@=\u00a7f" + (self != null && pub.body.contains(self) ? "是" : "否"));
    }

    private void listAll(ChatOptimize chat) {
        List<String> players = chat.blockedPlayerList();
        List<String> messages = chat.blockedMessageList();
        this.sendChatMessage("\u00a7a" + TranslationDict.tr("[ChatOptimize] Blocked players (", "[聊天优化] 屏蔽玩家（") + players.size() + "）："
            + (players.isEmpty() ? "\u00a77-" : "\u00a7f" + String.join("\u00a77, \u00a7f", players)));
        this.sendChatMessage("\u00a7a" + TranslationDict.tr("[ChatOptimize] Blocked messages (", "[聊天优化] 屏蔽消息（") + messages.size() + "）：");
        int i = 1;
        for (String m : messages) {
            String shown = m.length() > 60 ? m.substring(0, 60) + "…" : m;
            this.sendChatMessage("  \u00a77" + (i++) + ". \u00a7f" + shown);
        }
        this.sendChatMessage("\u00a77" + TranslationDict.tr("  similarity threshold: ", "  重合度阈值：") + "\u00a7f" + chat.similarityThresholdPublic());
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        if (count == 0) {
            return new String[]{"del", "msg", "delmsg", "list", "clear", "sim", "parse"};
        }
        return null;
    }
}
