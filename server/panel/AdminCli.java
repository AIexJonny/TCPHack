// F:/TCPHack/server/panel/AdminCli.java
package panel;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * 管理员命令行 —— 建代理账号、划拨激活码。
 *
 * <p><b>为什么需要它</b>：网页端**只有登录、没有注册**（业主明确要求），
 * 所以账号与配额必须从后端产生。这个 CLI 就是那个后端入口 ——
 * 它跑在服务端本机，网页端碰不到它。
 *
 * <p><b>口令为什么不走命令行参数</b>：命令行参数会出现在进程列表里
 * （Linux 的 {@code ps}、Windows 的任务管理器都能看到），
 * 等于把口令写在墙上。所以这里**一律交互式输入**，且不回显。
 * 若当前环境拿不到控制台（比如被重定向），则拒绝执行而不是退化成明文参数。
 *
 * <pre>
 * 用法（在 server/ 目录内执行）：
 *   java -cp PanelServer.jar panel.AdminCli list
 *   java -cp PanelServer.jar panel.AdminCli create-agent &lt;用户名&gt; &lt;配额&gt;
 *   java -cp PanelServer.jar panel.AdminCli allocate &lt;用户名&gt; &lt;数量&gt;
 *   java -cp PanelServer.jar panel.AdminCli passwd &lt;用户名&gt;
 *   java -cp PanelServer.jar panel.AdminCli disable|enable &lt;用户名&gt;
 *   java -cp PanelServer.jar panel.AdminCli codes &lt;用户名&gt;
 * </pre>
 */
public final class AdminCli {

    private static Path dataDir = Paths.get("data");

    public static void main(String[] args) throws Exception {
        List<String> a = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if ("--data".equals(args[i]) && i + 1 < args.length) {
                dataDir = Paths.get(args[++i]);
            } else {
                a.add(args[i]);
            }
        }
        if (a.isEmpty()) {
            usage();
            return;
        }
        AgentStore store = new AgentStore(dataDir);
        switch (a.get(0)) {
            case "list" -> list(store);
            case "create-agent" -> createAgent(store, a);
            case "allocate" -> allocate(store, a);
            case "passwd" -> passwd(store, a);
            case "disable" -> setEnabled(store, a, false);
            case "enable" -> setEnabled(store, a, true);
            case "codes" -> codes(store, a);
            default -> usage();
        }
    }

    private static void usage() {
        System.out.println("用法（在 server/ 目录内执行）:");
        System.out.println("  java -cp PanelServer.jar panel.AdminCli list");
        System.out.println("  java -cp PanelServer.jar panel.AdminCli create-agent <用户名> <配额>");
        System.out.println("  java -cp PanelServer.jar panel.AdminCli allocate <用户名> <数量>");
        System.out.println("  java -cp PanelServer.jar panel.AdminCli passwd <用户名>");
        System.out.println("  java -cp PanelServer.jar panel.AdminCli disable|enable <用户名>");
        System.out.println("  java -cp PanelServer.jar panel.AdminCli codes <用户名>");
        System.out.println("可选: --data <目录>   默认 data（必须与 PanelServer 用同一个）");
    }

    private static void list(AgentStore store) {
        System.out.printf("%-20s %8s %8s %8s %8s%n", "用户名", "总配额", "已领取", "剩余", "状态");
        int n = 0;
        for (AgentStore.Agent ag : store.all()) {
            System.out.printf("%-20s %8d %8d %8d %8s%n", ag.username(), ag.quota(), ag.issued(),
                    store.remaining(ag.username()), ag.enabled() ? "启用" : "停用");
            n++;
        }
        if (n == 0) {
            System.out.println("(还没有代理账号，用 create-agent 建一个)");
        }
    }

    private static void createAgent(AgentStore store, List<String> a) throws Exception {
        if (a.size() < 3) {
            System.out.println("用法: create-agent <用户名> <配额>");
            return;
        }
        String username = a.get(1);
        int quota;
        try {
            quota = Integer.parseInt(a.get(2));
        } catch (NumberFormatException e) {
            System.out.println("配额必须是整数");
            return;
        }
        char[] pw = readPasswordTwice("为 " + username + " 设置口令");
        if (pw == null) {
            return;
        }
        String err = store.createAgent(username, new String(pw), quota);
        java.util.Arrays.fill(pw, '\u0000');
        if (err != null) {
            System.out.println("失败: " + err);
            return;
        }
        System.out.println("已创建代理账号: " + username + "（配额 " + quota + "）");
        System.out.println("下一步: 用 allocate " + username + " <数量> 从激活码池划拨给他");
    }

    /** 从 data/activation_codes.txt 里取 N 个 UNUSED 的码划拨给代理。 */
    private static void allocate(AgentStore store, List<String> a) throws Exception {
        if (a.size() < 3) {
            System.out.println("用法: allocate <用户名> <数量>");
            return;
        }
        String username = a.get(1);
        if (store.find(username) == null) {
            System.out.println("没有这个代理账号: " + username);
            return;
        }
        int want;
        try {
            want = Integer.parseInt(a.get(2));
        } catch (NumberFormatException e) {
            System.out.println("数量必须是整数");
            return;
        }
        Path pool = dataDir.resolve("activation_codes.txt");
        if (!Files.isRegularFile(pool)) {
            System.out.println("找不到激活码池: " + pool.toAbsolutePath());
            return;
        }
        // ⚠️ 必须排除「已经划给任何人」的码，否则连着跑两次 allocate 会把**同一批码**
        //    再发一遍，agent_codes.txt 里出现重复条目、配额被重复累加。
        //    （实测踩过：建了一个账号、配额 20，连划两次后显示 40。）
        java.util.Set<String> alreadyAllocated = new java.util.HashSet<>();
        for (AgentStore.CodeEntry c : store.allCodes()) {
            alreadyAllocated.add(c.code);
        }

        // 只取状态为 UNUSED 的行；**码本身留在池子里不动** ——
        // 玩家激活时 AuthServer 仍要从这个文件里读到它。
        List<String> picked = new ArrayList<>();
        for (String line : Files.readAllLines(pool, StandardCharsets.UTF_8)) {
            if (picked.size() >= want) {
                break;
            }
            String[] parts = line.split(":", 2);
            if (parts.length == 2 && "UNUSED".equals(parts[1].trim()) && !parts[0].trim().isEmpty()
                    && !alreadyAllocated.contains(parts[0].trim())) {
                picked.add(parts[0].trim());
            }
        }
        if (picked.isEmpty()) {
            System.out.println("激活码池里没有**尚未划拨**的 UNUSED 码");
            System.out.println("（池子里未使用的码可能都已经分给别的代理了；先补码或回收）");
            return;
        }
        if (picked.size() < want) {
            System.out.println("提示: 池子里只剩 " + picked.size() + " 个未使用的码，按实际数量划拨");
        }
        store.allocate(username, picked);
        System.out.println("已划拨 " + picked.size() + " 个激活码给 " + username);
        System.out.println("该代理现在剩余可领: " + store.remaining(username));
    }

    private static void passwd(AgentStore store, List<String> a) throws Exception {
        if (a.size() < 2) {
            System.out.println("用法: passwd <用户名>");
            return;
        }
        char[] pw = readPasswordTwice("为 " + a.get(1) + " 设置新口令");
        if (pw == null) {
            return;
        }
        String err = store.changePassword(a.get(1), new String(pw));
        java.util.Arrays.fill(pw, '\u0000');
        System.out.println(err == null ? "口令已更新" : "失败: " + err);
    }

    private static void setEnabled(AgentStore store, List<String> a, boolean enabled) throws Exception {
        if (a.size() < 2) {
            System.out.println("用法: " + (enabled ? "enable" : "disable") + " <用户名>");
            return;
        }
        String err = store.setEnabled(a.get(1), enabled);
        System.out.println(err == null ? (enabled ? "已启用" : "已停用") : "失败: " + err);
    }

    private static void codes(AgentStore store, List<String> a) {
        if (a.size() < 2) {
            System.out.println("用法: codes <用户名>");
            return;
        }
        int shown = 0;
        for (AgentStore.CodeEntry c : store.codesOf(a.get(1))) {
            System.out.println((c.issued ? "[已领取] " : "[未领取] ") + c.code);
            shown++;
        }
        System.out.println("共 " + shown + " 个");
    }

    /** 交互式读口令并二次确认。拿不到控制台就返回 null（**不退化成命令行参数**）。 */
    private static char[] readPasswordTwice(String prompt) {
        java.io.Console console = System.console();
        if (console == null) {
            System.out.println("当前环境没有交互式控制台，无法安全输入口令。");
            System.out.println("请在真正的命令行窗口里执行（不要用管道/重定向）。");
            return null;
        }
        char[] first = console.readPassword("%s（至少 16 位，含大小写/数字/符号中至少 3 类）: ", prompt);
        if (first == null) {
            return null;
        }
        char[] second = console.readPassword("再输入一次确认: ");
        if (second == null || !java.util.Arrays.equals(first, second)) {
            java.util.Arrays.fill(first, '\u0000');
            if (second != null) {
                java.util.Arrays.fill(second, '\u0000');
            }
            System.out.println("两次输入不一致，已取消");
            return null;
        }
        java.util.Arrays.fill(second, '\u0000');
        return first;
    }

    private AdminCli() {
    }
}
