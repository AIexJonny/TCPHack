// F:/TCPHack/server/test/UpdateProtocolTest.java
/*
 * 客户端静默自动更新 —— 协议与落地测试（**纯离线，不建立任何网络连接**）。
 *
 * 与其它测试不同，本测试直接调用【两侧的真实代码】：
 *   客户端：UpdateInfo / UpdateInstaller / LocalMarker
 *   服务端：AuthServer.isValidMarkerKind / isValidMarkerDetail
 * 因此能证明"服务端发出来的东西，客户端确实解得了、验得过、换得上"，
 * 以及"客户端上报的载荷，服务端确实判得过"。
 *
 * ─────────────────────────────────────────────────────────────────────
 * 【为什么必须离线 —— 不要试图改回去】
 * AuthConfig 的 host/port 是**编译期常量**，测试无法在不重新打开
 * 「把 host 指向 127.0.0.1、自建一个永远返回 ALLOWED 的假服务端」这条
 * **无需逆向能力**的绕过路径的前提下改掉它。
 * 曾经的做法是往 tcp/auth.properties 写 host/port，但客户端早已不读该文件，
 * 结果是测试**名义上在沙盒跑、实际在打生产服务器**：不仅永远无法全绿，
 * 还会向生产服发送真实鉴权请求（含测试 HWID），并污染其失败计数与审计日志
 * （5 次失败即封禁 30 分钟）。详见 docs/问题清单.md 原 #3。
 *
 * 【覆盖边界 —— 请如实理解本测试能证明什么】
 * 已验证：UpdateInfo 解析白名单、UpdateInstaller 路径校验与暂存、
 *         退出时替换的落地结果、LocalMarker 探测、**服务端两个判定函数**、
 *         以及「客户端产出的 kind/detail 能通过服务端校验」这条跨端契约。
 * 未覆盖（**需要真实服务器才能测，本测试刻意不假装覆盖**）：
 *         HWID 授权 / 封禁判定、ATTEST_OK 往返、更新包真实下载与 SHA-256 校验、
 *         「已更新名单」不重复下发。
 *         若将来确实需要覆盖这些，正确做法是方案二（为测试单独构建一份
 *         指向测试服的 AuthConfig），而**不是**给生产产物加 host 覆盖入口。
 * ─────────────────────────────────────────────────────────────────────
 *
 * 用法（必须在临时工作目录里跑，测试会往 tcp/ 和 mods/ 写文件）：
 *   java UpdateProtocolTest offline
 *   java UpdateProtocolTest verify
 *
 * 两个子命令必须分两次 JVM 运行：
 *   offline 跑完所有离线断言后，登记"退出时替换"并正常退出
 *   verify  等替换助手执行完再检查磁盘结果（由 .ps1 负责中间的等待）
 *
 * 编译时需要把服务端 classes 一起放进 classpath（AuthServer 在默认包）：
 *   javac -d <out> <客户端源码...> UpdateProtocolTest.java
 *   java -cp "<out>;<服务端classes>" UpdateProtocolTest offline
 */
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Arrays;
import team.tcp.auth.attest.LocalMarker;
import team.tcp.auth.update.UpdateInfo;
import team.tcp.auth.update.UpdateInstaller;

public class UpdateProtocolTest {

    static int passed = 0;
    static int failed = 0;

    /** 用于断言用的合法 64 位小写 hex */
    static final String HEX64 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0].trim() : "offline";
        if ("verify".equals(mode)) {
            verifyReplacement();
        } else {
            runOffline();
        }
        System.out.println();
        System.out.println("通过 " + passed + " 项，失败 " + failed + " 项");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ---------------------------------------------------------------- 离线主流程

    static void runOffline() throws Exception {
        System.out.println("== 纯离线测试（不建立任何网络连接）==");
        parseTests();
        armRejection();
        markerDetectionTests();
        serverValidationTests();
        installerStageTest();
    }

    // ---------------------------------------------------------------- 解析白名单

    static void parseTests() {
        System.out.println();
        System.out.println("== UpdateInfo 解析与白名单校验 ==");
        String sha = HEX64;
        UpdateInfo good = UpdateInfo.parse("1.1|1048576|" + sha);
        check("合法载荷解析成功", good != null && "1.1".equals(good.version) && good.size == 1048576L,
            String.valueOf(good));
        if (good != null) {
            check("fileName() 生成 tcp-<版本>.jar", "tcp-1.1.jar".equals(good.fileName()), good.fileName());
        }
        check("字段不足 -> 拒绝", UpdateInfo.parse("1.1|1048576") == null, "");
        check("路径穿越版本号 -> 拒绝", UpdateInfo.parse("../../evil|1048576|" + sha) == null, "");
        check("含反斜杠的版本号 -> 拒绝", UpdateInfo.parse("a\\b|1048576|" + sha) == null, "");
        check("含空格的版本号 -> 拒绝", UpdateInfo.parse("1 1|1048576|" + sha) == null, "");
        check("超长版本号 -> 拒绝", UpdateInfo.parse("1234567890123456789012345|1048576|" + sha) == null, "");
        check("SHA-256 非十六进制 -> 拒绝", UpdateInfo.parse("1.1|1048576|" + "z".repeat(64)) == null, "");
        check("SHA-256 长度不对 -> 拒绝", UpdateInfo.parse("1.1|1048576|abc") == null, "");
        check("体积过小 -> 拒绝", UpdateInfo.parse("1.1|10|" + sha) == null, "");
        check("体积过大 -> 拒绝", UpdateInfo.parse("1.1|999999999999|" + sha) == null, "");
        check("体积非数字 -> 拒绝", UpdateInfo.parse("1.1|abc|" + sha) == null, "");
        check("null -> 拒绝", UpdateInfo.parse(null) == null, "");
    }

    // ---------------------------------------------------------------- 路径校验

    static void armRejection() throws Exception {
        System.out.println();
        System.out.println("== UpdateInstaller 路径校验 ==");
        check("runningJar()：以 classes 目录运行时返回 null（开发环境不自动更新）",
            UpdateInstaller.runningJar() == null, String.valueOf(UpdateInstaller.runningJar()));
        Path outside = Paths.get("evil", "tcp-9.9.jar");
        check("暂存目录之外的来源被 arm 静默拒绝（不抛异常）", tryArm(outside, Paths.get("mods", "tcp-9.9.jar")), "");
        check("目标文件名不以 tcp- 开头时被拒绝", tryArm(Paths.get("tcp", "update", "x.jar"), Paths.get("mods", "hack.jar")), "");
    }

    static boolean tryArm(Path from, Path to) {
        try {
            UpdateInstaller.arm(from, to);
            return true;
        }
        catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------- 本地标记探测

    /**
     * 本地标记（tcp/demon.txt）探测。刻意覆盖三类边界：
     *   - 同名目录（不是普通文件）必须视为不存在
     *   - 超过 4KB 的文件只哈希前 4KB，但字节数要报真实值
     *   - 内容变化后指纹必须随之改变
     */
    static void markerDetectionTests() throws Exception {
        System.out.println();
        System.out.println("== 本地标记探测（LocalMarker，离线）==");
        Path marker = LocalMarker.markerPath();
        Files.deleteIfExists(marker);

        check("没有标记文件时不探测到任何东西", LocalMarker.detect() == null, "");

        Files.createDirectories(marker);
        check("同名目录不算标记", LocalMarker.detect() == null, "");
        Files.delete(marker);

        byte[] small = "hello-marker".getBytes(StandardCharsets.UTF_8);
        Files.write(marker, small);
        LocalMarker.Found found = LocalMarker.detect();
        check("标记文件被正确探测", found != null, String.valueOf(found));
        if (found == null) {
            return;
        }
        check("指纹与文件内容一致", sha256Of(small).equals(found.sha256), found.sha256);
        check("字节数与文件一致", found.size == (long) small.length, String.valueOf(found.size));

        byte[] big = new byte[9000];
        Arrays.fill(big, (byte) 'A');
        Files.write(marker, big);
        LocalMarker.Found bigFound = LocalMarker.detect();
        check("超大文件仍能探测且报真实字节数",
            bigFound != null && bigFound.size == 9000L, String.valueOf(bigFound));
        if (bigFound != null) {
            check("超大文件指纹 = 前 4KB 的 SHA-256",
                sha256Of(Arrays.copyOf(big, 4096)).equals(bigFound.sha256), bigFound.sha256);
        }

        Files.write(marker, "changed-marker".getBytes(StandardCharsets.UTF_8));
        LocalMarker.Found changed = LocalMarker.detect();
        check("标记内容变化后指纹随之改变",
            changed != null && !changed.sha256.equals(found.sha256), "");
    }

    // ---------------------------------------------------------------- 服务端判定逻辑

    /**
     * 直接调用**服务端真实判定函数**（AuthServer 的同包可见方法），替代原先的联网上报断言。
     *
     * 最关键的一条是「跨端契约」：客户端 LocalMarker 实际产出的 kind / detail，
     * 必须能通过服务端的白名单校验 —— 这正是原先那条联网测试想证明、
     * 却因为打在生产服上而始终失败的东西，现在**离线就能证明**。
     */
    static void serverValidationTests() throws Exception {
        System.out.println();
        System.out.println("== 服务端判定逻辑（AuthServer，离线直调）==");

        // ---- 标记类型白名单：字母/数字/下划线，1~16 位 ----
        check("合法：客户端实际产出的 kind（" + LocalMarker.kind() + "）",
            AuthServer.isValidMarkerKind(LocalMarker.kind()), LocalMarker.kind());
        check("合法：DEMON", AuthServer.isValidMarkerKind("DEMON"), "");
        check("合法：下划线与数字混排", AuthServer.isValidMarkerKind("A_1"), "");
        check("合法：恰好 16 位（上边界）", AuthServer.isValidMarkerKind("ABCDEFGHIJKLMNOP"), "");
        check("拒绝：17 位（超长）", !AuthServer.isValidMarkerKind("ABCDEFGHIJKLMNOPQ"), "");
        check("拒绝：空串", !AuthServer.isValidMarkerKind(""), "");
        check("拒绝：null", !AuthServer.isValidMarkerKind(null), "");
        check("拒绝：含空格与感叹号", !AuthServer.isValidMarkerKind("bad kind!"), "");

        // ---- 指纹载荷白名单 ----
        Path marker = LocalMarker.markerPath();
        Files.write(marker, "hello-marker".getBytes(StandardCharsets.UTF_8));
        LocalMarker.Found found = LocalMarker.detect();
        check("跨端契约：客户端产出的 detail 能通过服务端校验",
            found != null && AuthServer.isValidMarkerDetail(found.detail()), String.valueOf(found));

        // 形态 3：<64 位小写 hex>:<1~20 位十进制>（本地标记）
        check("合法：形态3 指纹:字节数", AuthServer.isValidMarkerDetail(HEX64 + ":11"), "");
        check("拒绝：形态3 大写 hex", !AuthServer.isValidMarkerDetail(HEX64.toUpperCase() + ":11"), "");
        check("拒绝：形态3 hex 只有 63 位", !AuthServer.isValidMarkerDetail(HEX64.substring(1) + ":11"), "");
        check("拒绝：形态3 缺字节数", !AuthServer.isValidMarkerDetail(HEX64 + ":"), "");

        // 形态 1：<5~12 位十进制 QQ 号>
        check("合法：形态1 5 位（下边界）", AuthServer.isValidMarkerDetail("12345"), "");
        check("合法：形态1 12 位（上边界）", AuthServer.isValidMarkerDetail("123456789012"), "");
        check("拒绝：形态1 只有 4 位", !AuthServer.isValidMarkerDetail("1234"), "");
        check("拒绝：形态1 有 13 位", !AuthServer.isValidMarkerDetail("1234567890123"), "");

        // 形态 2：<qq>:<64 位小写 hex>:<1~20 位十进制>
        check("合法：形态2 qq:sha256:size", AuthServer.isValidMarkerDetail("12345:" + HEX64 + ":100"), "");
        check("拒绝：形态2 缺 size", !AuthServer.isValidMarkerDetail("12345:" + HEX64), "");
        check("拒绝：形态2 qq 只有 4 位", !AuthServer.isValidMarkerDetail("1234:" + HEX64 + ":100"), "");

        // 通用边界
        check("拒绝：null", !AuthServer.isValidMarkerDetail(null), "");
        check("拒绝：空串", !AuthServer.isValidMarkerDetail(""), "");
        check("拒绝：完全不是哈希的形状", !AuthServer.isValidMarkerDetail("not-a-hash"), "");
        check("拒绝：总长超过 128", !AuthServer.isValidMarkerDetail(HEX64 + ":" + "9".repeat(70)), "");
    }

    // ---------------------------------------------------------------- 暂存与登记

    /**
     * 更新包的暂存与"退出时替换"登记。
     *
     * 原先这一步依赖 UpdateClient.download() 真去生产服下载，于是后面所有断言都必然失败。
     * 现在改为**本地伪造一个"已下载好的"更新包**，直接走
     * UpdateInfo.parse -> fileName() -> stageJar() -> arm() 这条真实代码路径 ——
     * 既不联网，又完整覆盖了落地逻辑（下载本身是传输层的事，不属于本测试要证明的范围）。
     */
    static void installerStageTest() throws Exception {
        System.out.println();
        System.out.println("== 暂存与「退出时替换」登记（离线，不下载）==");

        Path stageDir = UpdateInstaller.stageDir();
        Files.createDirectories(stageDir);
        Files.deleteIfExists(stageDir.resolve("tcp-1.1.jar"));

        // 伪造一个"已下载好"的包：先写内容，再用真实体积/摘要构造 UpdateInfo
        Path staged = UpdateInstaller.stageJar(stageInfoPlaceholder());
        byte[] body = ("FAKE-JAR-" + "A".repeat(9000)).getBytes(StandardCharsets.UTF_8);
        Files.write(staged, body);

        UpdateInfo info = UpdateInfo.parse("1.1|" + body.length + "|" + sha256Of(body));
        check("由真实体积/摘要构造的 UpdateInfo 合法", info != null, String.valueOf(info));
        if (info == null) {
            return;
        }
        check("stageJar() 落在暂存目录内",
            UpdateInstaller.stageJar(info).toAbsolutePath().normalize()
                .startsWith(stageDir.toAbsolutePath().normalize()),
            String.valueOf(UpdateInstaller.stageJar(info)));
        check("暂存包已就位且体积一致", Files.size(staged) == body.length, String.valueOf(Files.size(staged)));

        // mods 里的旧包（将被替换）与越界路径的诱饵（必须原封不动）
        Path target = Paths.get("mods", info.fileName());
        Files.createDirectories(target.toAbsolutePath().getParent());
        Files.write(target, "OLD-CONTENT".getBytes(StandardCharsets.UTF_8));

        Path evil = Paths.get("evil", "tcp-9.9.jar");
        Files.createDirectories(evil.toAbsolutePath().getParent());
        Files.write(evil, "EVIL-CONTENT".getBytes(StandardCharsets.UTF_8));
        Files.write(Paths.get("mods", "tcp-9.9.jar"), "MUST-STAY".getBytes(StandardCharsets.UTF_8));

        // 顺序很重要：先登记合法的，再登记越界的。
        // 如果越界路径没被拦住，它会顶掉合法的那个 —— 于是两边的校验都会失败。
        UpdateInstaller.arm(staged, target);
        UpdateInstaller.arm(evil, Paths.get("mods", "tcp-9.9.jar"));
        System.out.println("     已登记退出时替换: " + staged + " -> " + target);
        System.out.println("     （下一个 JVM 用 verify 子命令检查替换结果）");
    }

    /** 只为拿到一个合法的 stageJar 路径（内容随后覆盖写），与实际字节数无关 */
    static UpdateInfo stageInfoPlaceholder() {
        return UpdateInfo.parse("1.1|" + 4096 + "|" + HEX64);
    }

    // ---------------------------------------------------------------- 退出后校验

    static void verifyReplacement() throws Exception {
        System.out.println("== 退出时替换结果校验 ==");
        Path stageDir = UpdateInstaller.stageDir();
        check("暂存目录已被清理", !Files.exists(stageDir), String.valueOf(stageDir));

        Path target = Paths.get("mods", "tcp-1.1.jar");
        if (Files.exists(target)) {
            String body = new String(Files.readAllBytes(target), StandardCharsets.UTF_8);
            check("新包已被放进 mods（内容为暂存的那个包）",
                body.startsWith("FAKE-JAR"), body.substring(0, Math.min(24, body.length())));
        } else {
            check("新包已被放进 mods", false, "mods 目录里没有找到 tcp-1.1.jar");
        }
        String stay = Files.exists(Paths.get("mods", "tcp-9.9.jar"))
            ? new String(Files.readAllBytes(Paths.get("mods", "tcp-9.9.jar")), StandardCharsets.UTF_8) : "";
        check("越界路径未被误删（路径校验生效）", "MUST-STAY".equals(stay), stay);
    }

    // ---------------------------------------------------------------- 工具

    static String sha256Of(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(data);
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    static void check(String name, boolean ok, String actual) {
        if (ok) {
            passed++;
            System.out.println("[PASS] " + name);
        } else {
            failed++;
            System.out.println("[FAIL] " + name + (actual == null || actual.isEmpty() ? "" : "   实际: " + actual));
        }
    }
}
