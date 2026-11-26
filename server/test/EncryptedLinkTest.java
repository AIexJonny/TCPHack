// F:/TCPHack/server/test/EncryptedLinkTest.java
/*
 * 加密链路测试：在真实 socket 上与真实服务端通信，全程走 AES-256-GCM。
 *
 * 与 CryptoInteropTest 的区别：
 *   那个测的是"两份实现能不能互相解密"，这个测的是"线上跑起来到底通不通"。
 *
 * 用法：java EncryptedLinkTest <authToken> [host] [port]
 */
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import javax.crypto.spec.SecretKeySpec;

public class EncryptedLinkTest {

    static int passed = 0;
    static int failed = 0;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.out.println("usage: EncryptedLinkTest <authToken> [host] [port]");
            System.exit(2);
        }
        String token = args[0].trim();
        String host = args.length > 1 ? args[1] : "127.0.0.1";
        int port = args.length > 2 ? Integer.parseInt(args[2]) : 10407;

        SecretKeySpec key = team.tcp.auth.TransportCrypto.deriveKey(token);
        if (key == null) {
            System.out.println("FAIL: 无法派生传输密钥");
            System.exit(1);
        }

        String hwid = "ENCLINK" + System.currentTimeMillis() % 100000 + "0000000000";

        check("加密 VERIFY 有响应", send(host, port, key, "VERIFY:" + hwid) != null);
        check("未授权设备返回 DENIED，响应成功解密", "DENIED".equals(send(host, port, key, "VERIFY:" + hwid)));
        check("加密 ACTIVATE 无效码返回 ACTIVATION_INVALID",
            "ACTIVATION_INVALID".equals(send(host, port, key, "ACTIVATE:" + hwid + ":TCP-NOTEXIST")));
        check("加密 AUTH_TOKEN 返回 AUTH_SUCCESS", "AUTH_SUCCESS".equals(send(host, port, key, "AUTH_TOKEN:" + token)));
        check("加密 AUTH_TOKEN 错误令牌返回 AUTH_FAILED",
            "AUTH_FAILED".equals(send(host, port, key, "AUTH_TOKEN:deadbeefdeadbeefdeadbeefdeadbeef")));
        check("明文协议仍可用（向后兼容）", "DENIED".equals(sendRaw(host, port, "VERIFY:" + hwid, null)));

        SecretKeySpec wrongKey = team.tcp.auth.TransportCrypto.deriveKey("00000000000000000000000000000000");
        String withWrongKey = sendRaw(host, port,
            team.tcp.auth.TransportCrypto.encrypt(wrongKey,
                team.tcp.auth.TransportCrypto.wrapRequest("VERIFY:" + hwid)), null);
        check("错误密钥的加密请求不会泄露也无法通过", !"ALLOWED".equals(withWrongKey));

        String sealed = team.tcp.auth.TransportCrypto.encrypt(key,
            team.tcp.auth.TransportCrypto.wrapRequest("ACTIVATE:" + hwid + ":SECRETCODE"));
        check("线路上不出现激活码明文", sealed != null && !sealed.contains("SECRETCODE"));
        check("线路上不出现 HWID 明文", sealed != null && !sealed.contains(hwid));

        System.out.println();
        System.out.println("通过 " + passed + " 项，失败 " + failed + " 项");
        if (failed > 0) {
            System.exit(1);
        }
    }

    /** 按客户端协议发一条加密请求并解密响应 */
    static String send(String host, int port, SecretKeySpec key, String payload) throws Exception {
        String sealed = team.tcp.auth.TransportCrypto.encrypt(key,
            team.tcp.auth.TransportCrypto.wrapRequest(payload));
        return sendRaw(host, port, sealed, key);
    }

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
                return null;
            }
            line = line.trim();
            if (team.tcp.auth.TransportCrypto.isEncrypted(line)) {
                String plain = team.tcp.auth.TransportCrypto.decrypt(key, line);
                if (plain == null) {
                    return null;
                }
                return team.tcp.auth.TransportCrypto.unwrapResponse(plain);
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