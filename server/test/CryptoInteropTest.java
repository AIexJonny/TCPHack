// F:/TCPHack/server/test/CryptoInteropTest.java
/*
 * 跨端加解密互操作测试。
 *
 * 为什么要单独测：
 *   服务端与客户端各有一份 TransportCrypto（服务端不能依赖游戏 jar），
 *   两份是不同 javac 编译的独立实现。只有真的能往返，加密才有效。
 *
 * 覆盖：双向往返、篡改检测、错误密钥、重放防护、明文误判。
 */
import java.lang.reflect.Method;

public class CryptoInteropTest {

    static int passed = 0;
    static int failed = 0;

    public static void main(String[] args) throws Exception {
        Class<?> serverSide = Class.forName("TransportCrypto");
        Class<?> clientSide = Class.forName("team.tcp.auth.TransportCrypto");

        System.out.println("server TransportCrypto: " + serverSide.getName());
        System.out.println("client TransportCrypto: " + clientSide.getName());
        System.out.println();

        String token = "0123456789abcdef0123456789abcdef";
        Object keyA = call(serverSide, "deriveKey", token);
        Object keyB = call(clientSide, "deriveKey", token);
        Object wrongKey = call(clientSide, "deriveKey", "ffffffffffffffffffffffffffffffff");

        check("两端由同一 token 派生的密钥可用", keyA != null && keyB != null);

        String original = "VERIFY:ABCDEF123456";
        String sealedByServer = (String) call(serverSide, "encrypt", keyA, original);
        String openedByClient = (String) call(clientSide, "decrypt", keyB, sealedByServer);
        check("服务端加密 -> 客户端解密成功", original.equals(openedByClient));
        check("密文带 E1: 前缀", sealedByServer != null && sealedByServer.startsWith("E1:"));
        check("密文不包含明文内容", sealedByServer != null && !sealedByServer.contains("ABCDEF123456"));

        String sealedByClient = (String) call(clientSide, "encrypt", keyB, "ACTIVATE:hwid:TCP-XXXX");
        String openedByServer = (String) call(serverSide, "decrypt", keyA, sealedByClient);
        check("客户端加密 -> 服务端解密成功", "ACTIVATE:hwid:TCP-XXXX".equals(openedByServer));

        String tampered = tamper(sealedByServer);
        String afterTamper = (String) call(clientSide, "decrypt", keyB, tampered);
        check("篡改一个字符后解密失败", afterTamper == null);

        String withWrongKey = (String) call(clientSide, "decrypt", wrongKey, sealedByServer);
        check("用错误密钥解密失败", withWrongKey == null);

        String envelope = (String) call(serverSide, "wrapRequest", "VERIFY:ABC");
        String stale = envelope.replaceFirst("ts=[0-9]+", "ts=" + (System.currentTimeMillis() - 10 * 60 * 1000L));
        String unwrappedStale = (String) call(serverSide, "unwrapRequest", stale);
        check("过期信封被拒绝（重放防护）", unwrappedStale == null);

        String fresh = (String) call(clientSide, "unwrapRequest", envelope);
        check("新鲜信封可正常拆开", "VERIFY:ABC".equals(fresh));

        String respEnv = (String) call(serverSide, "wrapResponse", "AUTH_SUCCESS");
        check("响应信封可拆开", "AUTH_SUCCESS".equals(call(clientSide, "unwrapResponse", respEnv)));

        check("明文 VERIFY:x 不被判为加密", Boolean.FALSE.equals(call(serverSide, "isEncrypted", "VERIFY:x")));
        check("空报文判为明文", Boolean.FALSE.equals(call(serverSide, "isEncrypted", "")));
        check("对明文调用解密返回 null", call(clientSide, "decrypt", keyB, "VERIFY:x") == null);

        check("空 token 无法派生密钥", call(serverSide, "deriveKey", "") == null);

        System.out.println();
        System.out.println("通过 " + passed + " 项，失败 " + failed + " 项");
        if (failed > 0) {
            System.exit(1);
        }
    }

    /** 翻转密文最后一个字符，制造完整性错误 */
    static String tamper(String message) {
        if (message == null || message.length() < 4) {
            return message;
        }
        char last = message.charAt(message.length() - 1);
        char replacement = (last == 'A') ? 'B' : 'A';
        return message.substring(0, message.length() - 1) + replacement;
    }

    static Object call(Class<?> target, String method, Object... args) throws Exception {
        for (Method m : target.getDeclaredMethods()) {
            if (m.getName().equals(method) && m.getParameterCount() == args.length) {
                m.setAccessible(true);
                return m.invoke(null, args);
            }
        }
        throw new NoSuchMethodException(target.getName() + "." + method);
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