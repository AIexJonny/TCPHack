// F:/TCPHack/server/test/CloudBindTest.java
/*
 * 云参设备绑定测试。
 *
 * 验证"令牌泄露也拿不到云参"这个安全目标：
 *   云参请求改为 AUTH_TOKEN:<token>:<hwid>，服务端同时校验令牌与设备授权。
 *
 * 用法：java CloudBindTest <authToken> [host] [port]
 */
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class CloudBindTest {

    static int passed = 0;
    static int failed = 0;

    public static void main(String[] args) throws Exception {
        String token = args.length > 0 ? args[0].trim() : "";
        String host = args.length > 1 ? args[1] : "127.0.0.1";
        int port = args.length > 2 ? Integer.parseInt(args[2]) : 26800;

        if (token.isEmpty()) {
            System.out.println("usage: CloudBindTest <authToken> [host] [port]");
            System.exit(2);
        }

        String unauthedHwid = "UNAUTHED" + System.currentTimeMillis() % 1000000 + "0000000000";
        String bannedHwid = "BANNEDHWID" + System.currentTimeMillis() % 1000000 + "000000";

        System.out.println("host=" + host + ":" + port);
        System.out.println();

        // 1. 错误令牌 + 任意 HWID -> 拒绝
        String r1 = send(host, port, "AUTH_TOKEN:wrong-token:" + unauthedHwid);
        check("错误令牌被拒绝", "AUTH_FAILED".equals(r1), r1);

        // 2. 正确令牌 + 未授权 HWID -> 拒绝（这就是"令牌泄露也没用"）
        String r2 = send(host, port, "AUTH_TOKEN:" + token + ":" + unauthedHwid);
        check("令牌正确但设备未授权 -> 拒绝（核心安全目标）",
            "AUTH_HWID_NOT_ALLOWED".equals(r2), r2);

        // 3. 正确令牌 + 不带 HWID（旧格式）-> 要求带 HWID，不再静默放行
        String r3 = send(host, port, "AUTH_TOKEN:" + token);
        check("旧格式（无 HWID）被要求补全", "AUTH_TOKEN_REQUIRES_HWID".equals(r3), r3);

        // 4. 随便伪造的 HWID 同样拿不到
        String r4 = send(host, port, "AUTH_TOKEN:" + token + ":FAKEHWID000000000000000000000000");
        check("伪造 HWID 被拒绝", "AUTH_HWID_NOT_ALLOWED".equals(r4), r4);

        System.out.println();
        System.out.println("通过 " + passed + " 项，失败 " + failed + " 项");
        if (failed > 0) {
            System.exit(1);
        }
    }

    /** 发一条明文请求，读一行响应；AUTH_SUCCESS 时把云参行也读掉 */
    static String send(String host, int port, String payload) throws Exception {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 5000);
            socket.setSoTimeout(5000);
            BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer.write(payload + System.lineSeparator());
            writer.flush();
            String line = reader.readLine();
            return line == null ? "(无响应)" : line.trim();
        }
    }

    static void check(String name, boolean ok, String actual) {
        if (ok) {
            passed++;
            System.out.println("[PASS] " + name);
        } else {
            failed++;
            System.out.println("[FAIL] " + name + "   实际返回: " + actual);
        }
    }
}
