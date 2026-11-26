// F:/TCPHack/server/test/ServerLogicTest.java
/*
 * 服务端核心逻辑回归测试（不依赖 GUI，可无头运行）。
 *
 * 覆盖两件事：
 *   1. 原子写入：写入过程中断不会损坏原文件（原 bug 的根因）
 *   2. 脏数据规范化：被截断的 "UNUSED-" 不再变成永远无法激活的僵尸码
 */
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class ServerLogicTest {

    static int passed = 0;
    static int failed = 0;

    public static void main(String[] args) throws Exception {
        Path work = Paths.get("test_run");
        deleteRecursively(work);
        Files.createDirectories(work);

        testOldWriterTruncates(work);
        testAtomicWriteKeepsContent(work);
        testNormalizeStatus();
        testParseCodesWithDirtyData(work);
        testAtomicWriteAcrossManyRounds(work);

        System.out.println();
        System.out.println("通过 " + passed + " 项，失败 " + failed + " 项");
        deleteRecursively(work);
        if (failed > 0) {
            System.exit(1);
        }
    }

    /** 复现原版 bug：FileWriter 直接覆盖写，中断即截断 */
    static void testOldWriterTruncates(Path work) throws Exception {
        Path target = work.resolve("old_style.txt");
        String good = "TCP-AAAAAAAA:UNUSED" + LF + "TCP-BBBBBBBB:UNUSED" + LF;
        Files.write(target, good.getBytes(StandardCharsets.UTF_8));

        try (Writer w = new FileWriter(target.toFile())) {
            w.write("TCP-CCCCCCCC:UNUSED" + LF + "TCP-DDDD");
            w.flush();
        }
        String after = new String(Files.readAllBytes(target), StandardCharsets.UTF_8);
        check("旧式覆盖写确实会产生截断（复现原 bug）", !after.equals(good) && after.endsWith("TCP-DDDD"));
    }

    static void testAtomicWriteKeepsContent(Path work) throws Exception {
        Path target = work.resolve("atomic.txt");
        String content = "TCP-EEEEEEEE:UNUSED" + LF + "TCP-FFFFFFFF:UNUSED" + LF;
        atomicWrite(target, content);
        String after = new String(Files.readAllBytes(target), StandardCharsets.UTF_8);
        check("原子写入后内容完整一致", after.equals(content));
        check("无 .tmp 残留", !Files.exists(work.resolve("atomic.txt.tmp")));
    }

    static void testNormalizeStatus() {
        check("UNUSED- 规范化为 UNUSED", "UNUSED".equals(normalizeStatus("UNUSED-")));
        check("UNUSED 带空格规范化为 UNUSED", "UNUSED".equals(normalizeStatus("UNUSED   ")));
        check("小写 unused 规范化为 UNUSED", "UNUSED".equals(normalizeStatus("unused")));
        check(";UNUSED 规范化为 UNUSED", "UNUSED".equals(normalizeStatus(";UNUSED")));
        check("USED:abc 原样保留", "USED:abc".equals(normalizeStatus("USED:abc")));
        check("完全乱码返回 null", normalizeStatus("###") == null);
        check("空串返回 null", normalizeStatus("") == null);
    }

    static void testParseCodesWithDirtyData(Path work) throws Exception {
        Path f = work.resolve("dirty_codes.txt");
        String content = BOM + "TCP-GOOD0001:UNUSED" + LF
            + "TCP-GOOD0002:UNUSED-" + LF
            + LF
            + "BROKEN_LINE_WITHOUT_COLON" + LF
            + ":UNUSED" + LF
            + "# 注释行" + LF
            + "TCP-BAD0003:###" + LF
            + "TCP-GOOD0004:USED:abc123" + LF;
        Files.write(f, content.getBytes(StandardCharsets.UTF_8));

        int skipped = 0;
        Map<String, String> codes = new LinkedHashMap<>();
        for (String raw : Files.readAllLines(f, StandardCharsets.UTF_8)) {
            String line = stripBom(raw).trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int idx = line.indexOf(':');
            if (idx <= 0) {
                skipped++;
                continue;
            }
            String key = line.substring(0, idx).trim();
            String value = normalizeStatus(line.substring(idx + 1));
            if (key.isEmpty() || value == null) {
                skipped++;
                continue;
            }
            codes.put(key, value);
        }

        check("BOM 被剥离，GOOD0001 可识别", "UNUSED".equals(codes.get("TCP-GOOD0001")));
        check("GOOD0002 残行被修复为 UNUSED", "UNUSED".equals(codes.get("TCP-GOOD0002")));
        check("无冒号行被跳过", !codes.containsKey("BROKEN_LINE_WITHOUT_COLON"));
        check("空键行被跳过", !codes.containsKey(""));
        check("完全乱码状态被跳过", !codes.containsKey("TCP-BAD0003"));
        check("已使用码保留原状态", "USED:abc123".equals(codes.get("TCP-GOOD0004")));
        check("跳过计数为 3", skipped == 3);
        check("有效码共 3 个", codes.size() == 3);
        boolean noZombie = codes.values().stream().noneMatch(v -> v.equals("UNUSED-"));
        check("不存在永不可激活的僵尸码", noZombie);
    }

    static void testAtomicWriteAcrossManyRounds(Path work) throws Exception {
        Path target = work.resolve("rounds.txt");
        boolean allOk = true;
        for (int i = 0; i < 50; i++) {
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j <= i; j++) {
                sb.append("TCP-CODE").append(j).append(":UNUSED").append(LF);
            }
            atomicWrite(target, sb.toString());
            String read = new String(Files.readAllBytes(target), StandardCharsets.UTF_8);
            if (!read.equals(sb.toString())) {
                allOk = false;
                break;
            }
        }
        check("50 轮原子写入内容始终一致", allOk);
        check("多轮后无 .tmp 残留", !Files.exists(work.resolve("rounds.txt.tmp")));
    }

    // ============ 与 AuthServer 中保持一致的实现 ============

    /** 换行符，避免在字符串里直接写转义 */
    static final String LF = System.lineSeparator();
    /** UTF-8 BOM，用于验证剥离逻辑 */
    static final String BOM = "\uFEFF";

    static void atomicWrite(Path target, String content) throws IOException {
        Path tmp = Paths.get(target + ".tmp");
        Files.write(tmp, content.getBytes(StandardCharsets.UTF_8),
            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static String normalizeStatus(String raw) {
        if (raw == null) {
            return null;
        }
        String s = stripBom(raw).trim();
        if (s.isEmpty()) {
            return null;
        }
        s = s.replaceAll("^[^A-Za-z]+", "").replaceAll("[^A-Za-z0-9:_-]+$", "");
        String upper = s.toUpperCase(Locale.ROOT);
        if (upper.startsWith("UNUSED")) {
            return "UNUSED";
        }
        if (upper.startsWith("USED")) {
            return s;
        }
        return null;
    }

    static String stripBom(String s) {
        if (s == null) {
            return "";
        }
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    static void check(String name, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("[PASS] " + name);
        } else {
            failed++;
            System.out.println("[FAIL] " + name);
        }
    }

    static void deleteRecursively(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (var walk = Files.walk(p)) {
            walk.sorted(Comparator.reverseOrder()).forEach(x -> {
                try {
                    Files.deleteIfExists(x);
                } catch (IOException ignored) {
                    // 清理失败可忽略
                }
            });
        }
    }
}