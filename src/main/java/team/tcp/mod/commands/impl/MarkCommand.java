// F:/TCPHack/src/main/java/team/tcp/mod/commands/impl/MarkCommand.java
package team.tcp.mod.commands.impl;

import team.tcp.api.utils.TranslationDict;
import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.impl.client.ChatOptimize;
import java.awt.Color;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code .mark} —— 管理聊天优化的<b>临时标记</b>。
 *
 * <p>临时标记只存在内存里（见 {@code ChatOptimize.tempMarks}），**重启即失效**，
 * 这是业主明确要求的：不想为一次临时认人就去改配置。
 *
 * <p>子命令：
 * <ul>
 *   <li>{@code .mark <名字> [颜色]}  添加/覆盖标记；不给颜色则用默认青色</li>
 *   <li>{@code .mark del <名字>}     删除一个标记</li>
 *   <li>{@code .mark clear}          清空全部标记</li>
 *   <li>{@code .mark list}           列出当前标记</li>
 *   <li>{@code .mark test <文本>}    回显这段文本的广告置信度，方便调阈值</li>
 * </ul>
 *
 * <p>颜色支持 6 位十六进制（如 {@code FF5555}）或常用中文色名。
 */
public class MarkCommand
extends Command {

    public MarkCommand() {
        super("mark", " <名字> [颜色] | del <名字> | clear | list | test <文本>");
    }

    @Override
    public void runCommand(String[] parameters) {
        if (parameters == null || parameters.length == 0) {
            this.sendUsage();
            return;
        }
        String sub = parameters[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "clear" -> {
                ChatOptimize.INSTANCE.clearTempMarks();
                this.sendChatMessage(TranslationDict.tr("\u00a7a[ChatOptimize] All temp marks cleared", "\u00a7a[聊天优化] 已清空全部临时标记"));
            }
            case "list" -> this.listMarks();
            case "del", "remove" -> {
                if (parameters.length < 2) {
                    this.sendUsage();
                    return;
                }
                boolean ok = ChatOptimize.INSTANCE.removeTempMark(parameters[1].trim());
                this.sendChatMessage(ok
                    ? TranslationDict.tr("\u00a7a[ChatOptimize] Removed ", "\u00a7a[聊天优化] 已删除标记 ") + parameters[1].trim()
                    : TranslationDict.tr("\u00a7c[ChatOptimize] No such mark: ", "\u00a7c[聊天优化] 没有这个标记：") + parameters[1].trim());
            }
            case "test" -> {
                if (parameters.length < 2) {
                    this.sendUsage();
                    return;
                }
                String text = String.join(" ", java.util.Arrays.copyOfRange(parameters, 1, parameters.length));
                this.sendChatMessage(TranslationDict.tr("\u00a77[ChatOptimize] Ad confidence = ", "\u00a77[聊天优化] 广告置信度 = ")
                    + "\u00a7f" + ChatOptimize.scoreOf(text) + "%\u00a77 / " + ChatOptimize.INSTANCE.adConfidencePublic());
            }
            default -> this.addMark(parameters);
        }
    }

    private void addMark(String[] parameters) {
        String name = parameters[0].trim();
        if (name.isEmpty()) {
            this.sendUsage();
            return;
        }
        Color color = DEFAULT_COLOR;
        if (parameters.length >= 2) {
            Color parsed = parseColor(parameters[1].trim());
            if (parsed == null) {
                this.sendChatMessage("\u00a7c" + TranslationDict.tr("[ChatOptimize] Bad color: ", "[聊天优化] 颜色无法识别：") + parameters[1]
                    + "\u00a77" + TranslationDict.tr(" (use RRGGBB or a color name)", "（用 6 位十六进制或色名）"));
                return;
            }
            color = parsed;
        }
        ChatOptimize.INSTANCE.addTempMark(name, color);
        this.sendChatMessage("\u00a7a" + TranslationDict.tr("[ChatOptimize] Marked ", "[聊天优化] 已标记 ") + "\u00a7f" + name
            + "\u00a7a -> \u00a7f#" + String.format("%06X", color.getRGB() & 0xFFFFFF)
            + "\u00a77" + TranslationDict.tr(" (temporary, gone after restart)", "（临时标记，重启即消失）"));
    }

    private void listMarks() {
        Map<String, Color> marks = ChatOptimize.marksSnapshot();
        if (marks.isEmpty()) {
            this.sendChatMessage("\u00a77" + TranslationDict.tr("[ChatOptimize] No temp marks. Usage: ", "[聊天优化] 当前没有临时标记。用法：")
                + team.tcp.tcp.getPrefix() + "mark <名字> [颜色]");
            return;
        }
        this.sendChatMessage("\u00a7a" + TranslationDict.tr("[ChatOptimize] Temp marks (", "[聊天优化] 临时标记（") + marks.size() + "）：");
        for (Map.Entry<String, Color> e : marks.entrySet()) {
            this.sendChatMessage("  \u00a7f" + e.getKey() + " \u00a77-> #" + String.format("%06X", e.getValue().getRGB() & 0xFFFFFF));
        }
    }

    /** 解析颜色：6 位十六进制，或常用中文色名 */
    private static Color parseColor(String raw) {
        String s = raw.trim();
        if (s.matches("(?i)[0-9a-f]{6}")) {
            return new Color(Integer.parseInt(s, 16));
        }
        return switch (s) {
            case "红", "红色", "red" -> new Color(0xFF5555);
            case "绿", "绿色", "green" -> new Color(0x55FF55);
            case "蓝", "蓝色", "blue" -> new Color(0x5555FF);
            case "黄", "黄色", "yellow" -> new Color(0xFFFF55);
            case "紫", "紫色", "purple" -> new Color(0xFF55FF);
            case "青", "青色", "cyan" -> new Color(0x55FFFF);
            case "白", "白色", "white" -> new Color(0xFFFFFF);
            case "橙", "橙色", "orange" -> new Color(0xFFAA00);
            case "粉", "粉色", "pink" -> new Color(0xFF9AA8);
            case "灰", "灰色", "gray" -> new Color(0xAAAAAA);
            default -> null;
        };
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        if (count == 0) {
            return new String[]{"del", "clear", "list", "test"};
        }
        return null;
    }

    private static final Color DEFAULT_COLOR = new Color(0x55FFFF);
}
