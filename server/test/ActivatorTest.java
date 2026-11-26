// F:/TCPHack/server/test/ActivatorTest.java
/*
 * 激活流程复现测试：拿服务端数据文件里的真实激活码，走完整 ACTIVATE 流程。
 * 目的：定位"一直提示激活码无效"的真实原因。
 *
 * 用法：java ActivatorTest <authToken> [host] [port]
 */
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;

public class ActivatorTest {

    static int passed = 0;
    static int failed = 0;

    public static void main(String[] args) throws Exception {
        String token = args.length > 0 ? args[0].trim() : "";
        String host = args.length > 1 ? args[1] : "127.0.0.1";
        int port = args.length > 2 ? Integer.parseInt(args[2]) : 10407;

        SecretKeySpec key = token.isEmpty() ? null
            : team.tcp.auth.TransportCrypto.deriveKey(token);

        // 从数据文件里挑一个真实未使用激活码
        String codeFromFile = pickUnusedCode();
        System.out.println("数据文件里选中的激活码: " + codeFromFile);
        System.out.println("传输加密: " + (key != null ? "开启" : "关闭"));
        System.out.println();

        String hwid = "ACTTEST" + System.currentTimeMillis() % 100000 + "00000";

        // 1. 先确认 VERIFY 返回 DENIED（未授权）
        String v = send(host, port, key, "VERIFY:" + hwid);
        System.out.println("VERIFY -> " + v);
        check("新设备初始为 DENIED", "DENIED".equals(v));

        // 2. 用真实激活码激活
        String a = send(host, port, key, "ACTIVATE:" + hwid + ":" + codeFromFile);
        System.out.println("ACTIVATE(" + codeFromFile + ") -> " + a);
        check("真实激活码激活成功", "ACTIVATION_SUCCESS".equals(a));

        // 3. 激活后再 VERIFY
        String v2 = send(host, port, key, "VERIFY:" + hwid);
        System.out.println("VERIFY -> " + v2);
        check("激活后 VERIFY 返回 ALLOWED", "ALLOWED".equals(v2));

        // 4. 同一个码再给别的设备用
        String a2 = send(host, port, key, "ACTIVATE:OTHERDEVICE000000000000000:" + codeFromFile);
        System.out.println("重复使用 -> " + a2);
        check("重复使用返回 ALREADY_USED", "ACTIVATION_ALREADY_USED".equals(a2));

        // 5. 不存在的码
        String a3 = send(host, port, key, "ACTIVATE:" + hwid + ":TCP-NOTEXIST9");
        System.out.println("不存在的码 -> " + a3);
        check("不存在的码返回 INVALID", "ACTIVATION_INVALID".equals(a3));

        // 6. 令牌不匹配：用错误密钥加密发请求，服务端必须回 AUTH_MISMATCH
        //    （这是"激活码无效"误报的根因场景）
        SecretKeySpec wrongKey = team.tcp.auth.TransportCrypto.deriveKey(
            "ffffffffffffffffffffffffffffffff");
        String mismatched = sendRaw(host, port,
            team.tcp.auth.TransportCrypto.encrypt(wrongKey,
                team.tcp.auth.TransportCrypto.wrapRequest("VERIFY:" + hwid)), null);
        System.out.println("错误令牌加密请求 -> " + mismatched);
        check("令牌不匹配返回 AUTH_MISMATCH（而非误导的 INVALID_REQUEST）",
            "AUTH_MISMATCH".equals(mismatched));

        // 7. 降级明文重发必须成功（客户端收到 AUTH_MISMATCH 后的自动回退路径）
        String fallback = sendRaw(host, port, "VERIFY:" + hwid, null);
        System.out.println("降级明文重发 -> " + fallback);
        check("降级明文重发可用", "ALLOWED".equals(fallback));

        System.out.println();
        System.out.println("通过 " + passed + " 项，失败 " + failed + " 项");
        if (failed > 0) {
            System.exit(1);
        }
    }

    /** 从 activation_codes.txt 里挑第一个 UNUSED 的码 */
    static String pickUnusedCode() throws Exception {
        String[] candidates = {
            "data/activation_codes.txt",
            "../data/activation_codes.txt"
        };
        for (String path : candidates) {
            if (!Files.exists(Paths.get(path))) {
                continue;
            }
            List<String> lines = Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8);
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int idx = line.indexOf(':');
                if (idx > 0 && line.substring(idx + 1).trim().equalsIgnoreCase("UNUSED")) {
                    return line.substring(0, idx).trim();
                }
            }
        }
        throw new IllegalStateException("在 data/activation_codes.txt 中找不到 UNUSED 激活码");
    }

    /** 原始收发：直接把 wire 发出去，响应按明文读（不做解密） */
    static String sendRaw(String host, int port, String wire, SecretKeySpec key) throws Exception {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 5000);
            socket.setSoTimeout(5000);
            BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer.write(wire + System.lineSeparator());
            writer.flush();
            String line = reader.readLine();
            if (line == null) {
                return "(无响应)";
            }
            line = line.trim();
            // 服务端对错误令牌的请求会回明文错误码，直接返回即可
            if (key != null && team.tcp.auth.TransportCrypto.isEncrypted(line)) {
                String plain = team.tcp.auth.TransportCrypto.decrypt(key, line);
                if (plain == null) {
                    return "(解密失败)";
                }
                String body = team.tcp.auth.TransportCrypto.unwrapResponse(plain);
                return body == null ? "(信封错误)" : body;
            }
            return line;
        }
    }

    static String send(String host, int port, SecretKeySpec key, String payload) throws Exception {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 5000);
            socket.setSoTimeout(5000);
            BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

            String wire = payload;
            if (key != null) {
                wire = team.tcp.auth.TransportCrypto.encrypt(key,
                    team.tcp.auth.TransportCrypto.wrapRequest(payload));
            }
            writer.write(wire + System.lineSeparator());
            writer.flush();

            String line = reader.readLine();
            if (line == null) {
                return "(无响应)";
            }
            line = line.trim();
            if (key != null && team.tcp.auth.TransportCrypto.isEncrypted(line)) {
                String plain = team.tcp.auth.TransportCrypto.decrypt(key, line);
                if (plain == null) {
                    return "(解密失败)";
                }
                String body = team.tcp.auth.TransportCrypto.unwrapResponse(plain);
                return body == null ? "(信封错误)" : body;
            }
            return line;
        }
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
}