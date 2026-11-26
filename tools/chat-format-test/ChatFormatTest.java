// F:/TCPHack/tools/chat-format-test/ChatFormatTest.java
// 独立运行（不依赖 Minecraft）：把 ChatOptimize 里的公屏解析规则抽出来，
// 拿真实游戏日志里的聊天行跑一遍，确认"哪条规则命中、解析出什么"。
//
// 为什么要有它：聊天格式随服务器而变，而颜色有没有生效在游戏里只能看到
// "改了 / 没改"两种结果，分不清是规则没命中还是别的原因。这个工具把中间结果摊开，
// 而且规则是**直接从 ChatOptimize.java 读的**，不存在测试与实现走偏的问题。
//
// 用法: java tools/chat-format-test/ChatFormatTest.java [日志路径]

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ChatFormatTest {

    private static final Path SOURCE =
            Path.of("src/main/java/team/tcp/mod/modules/impl/client/ChatOptimize.java");

    private static final Pattern RULE_LINE =
            Pattern.compile("Pattern\\.compile\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    public static void main(String[] args) throws IOException {
        List<Pattern> rules = loadRules();
        if (rules.isEmpty()) {
            System.out.println("!! 没能从 ChatOptimize.java 里读出 PUBLIC_CHAT 规则");
            return;
        }
        System.out.println("从 ChatOptimize.java 读到 " + rules.size() + " 条公屏规则");
        for (int i = 0; i < rules.size(); ++i) {
            System.out.println("  规则 #" + (i + 1) + " : " + rules.get(i).pattern());
        }

        Path log = Path.of(args.length > 0 ? args[0] : defaultLog());
        if (!Files.isRegularFile(log)) {
            System.out.println("!! 日志不存在: " + log);
            return;
        }
        System.out.println("日志: " + log);
        System.out.println();

        List<String> chats = new ArrayList<>();
        for (String line : Files.readAllLines(log, StandardCharsets.UTF_8)) {
            int idx = line.indexOf("[CHAT] ");
            if (idx < 0) {
                continue;
            }
            String payload = line.substring(idx + "[CHAT] ".length()).trim();
            if (!payload.isEmpty()) {
                chats.add(decolor(payload));
            }
        }
        System.out.println("日志里的聊天行: " + chats.size() + " 条");
        System.out.println();

        Map<String, Integer> perRule = new LinkedHashMap<>();
        int matched = 0;
        for (String chat : chats) {
            int rule = matchRule(rules, chat);
            perRule.merge(rule < 0 ? "未命中" : ("规则 #" + (rule + 1)), 1, Integer::sum);
            if (rule >= 0) {
                ++matched;
            }
        }
        System.out.println("=== 命中统计 ===");
        perRule.forEach((k, v) -> System.out.printf("  %-10s %5d 条%n", k, v));
        System.out.printf("  %-10s %5.1f%%%n", "命中率", 100.0 * matched / Math.max(1, chats.size()));
        System.out.println();

        System.out.println("=== 玩家发言的解析结果（最多 12 条）===");
        int shown = 0;
        for (String chat : chats) {
            int rule = matchRule(rules, chat);
            if (rule < 0) {
                continue;
            }
            Matcher m = rules.get(rule).matcher(chat);
            if (!m.matches()) {
                continue;
            }
            System.out.println("  [" + chat + "]");
            System.out.println("      规则#" + (rule + 1) + "  前缀=[" + m.group(1) + "]  名字=[" + m.group(2).trim()
                    + "]  分隔符=[" + m.group(3) + "]  正文=[" + m.group(4) + "]");
            if (++shown >= 12) {
                break;
            }
        }
    }

    private static int matchRule(List<Pattern> rules, String plain) {
        for (int i = 0; i < rules.size(); ++i) {
            if (rules.get(i).matcher(plain).matches()) {
                return i;
            }
        }
        return -1;
    }

    /** 模拟 Minecraft 的 Text#getString()：去掉 § 与其后的格式码 */
    private static String decolor(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); ++i) {
            char c = text.charAt(i);
            if (c == '\u00a7' && i + 1 < text.length()) {
                ++i;
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * 从 ChatOptimize.java 的 PUBLIC_CHAT 数组里抽规则。
     * 只做最小解析：抓 Pattern.compile("…") 的第一个字符串字面量，再把转义还原。
     */
    private static List<Pattern> loadRules() throws IOException {
        if (!Files.isRegularFile(SOURCE)) {
            System.out.println("!! 找不到源文件: " + SOURCE.toAbsolutePath());
            return List.of();
        }
        String source = Files.readString(SOURCE, StandardCharsets.UTF_8);
        int start = source.indexOf("Pattern[] PUBLIC_CHAT");
        if (start < 0) {
            return List.of();
        }
        int end = source.indexOf("};", start);
        String block = source.substring(start, end < 0 ? source.length() : end);
        List<Pattern> rules = new ArrayList<>();
        Matcher m = RULE_LINE.matcher(block);
        while (m.find()) {
            rules.add(Pattern.compile(unescape(m.group(1))));
        }
        return rules;
    }

    /** 还原 Java 字符串字面量里的转义（这里只需要处理反斜杠） */
    private static String unescape(String literal) {
        StringBuilder sb = new StringBuilder(literal.length());
        for (int i = 0; i < literal.length(); ++i) {
            char c = literal.charAt(i);
            if (c == '\\' && i + 1 < literal.length()) {
                sb.append(literal.charAt(++i));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String defaultLog() {
        return "D:/MissKingster396/我的世界/EMM Galaxy v1.2/.minecraft/versions/1.21.1-Fabric 0.18.4/logs/latest.log";
    }
}
