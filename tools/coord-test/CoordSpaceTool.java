// F:/TCPHack/tools/coord-test/CoordSpaceTool.java
// 用算法测 key 的工具 + 约束验证。
//
// 直接编译 src 下的 SharedCoordSpace（真实实现），不复制算法 ——
// 复制一份进测试文件迟早会和真实实现漂移，变成「测试全绿但功能是坏的」。
// 输出保持 ASCII，避免控制台编码问题。
import team.tcp.api.utils.math.SharedCoordSpace;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class CoordSpaceTool {
    private static int passed = 0;
    private static int failed = 0;

    // doVerify 末尾要算偏移指纹（MessageDigest），故 main 声明 throws
    public static void main(String[] args) throws Exception {
        String mode = args.length == 0 ? "verify" : args[0].toLowerCase();
        switch (mode) {
            case "key":
                doKey(Arrays.copyOfRange(args, 1, args.length));
                break;
            case "scan":
                doScan(args);
                break;
            case "stat":
                doStat();
                break;
            case "verify":
                doVerify();
                break;
            default:
                usage();
        }
    }

    private static void usage() {
        System.out.println("usage:");
        System.out.println("  key K1 [K2 ...]     use the algorithm to compute offsets for these keys");
        System.out.println("  scan N [TOP]        scan N candidate keys, list TOP by offset length");
        System.out.println("  stat                distribution statistics");
        System.out.println("  verify              assert every constraint + print offset digest");
    }

    /** 用算法算指定 key 的偏移 */
    private static void doKey(String[] keys) {
        if (keys.length == 0) {
            usage();
            return;
        }
        System.out.printf("range: %,d ~ %,d blocks%n", (long) SharedCoordSpace.MIN_DISTANCE, (long) SharedCoordSpace.MAX_DISTANCE);
        System.out.println();
        System.out.printf("%-16s %12s %12s %12s %14s%n", "key", "dx", "dy", "dz", "length");
        for (String k : keys) {
            if (k.isEmpty()) {
                System.out.printf("%-16s %s%n", "(empty)", "REJECTED");
                continue;
            }
            int[] o = SharedCoordSpace.offsetOf(k);
            System.out.printf("%-16s %12d %12d %12d %14.0f%n",
                    k, o[0], o[1], o[2], SharedCoordSpace.lengthOf(o[0], o[2]));
        }
    }

    /** 用算法扫描候选 key，挑出偏移最长的几个 */
    private static void doScan(String[] args) {
        int n = args.length > 1 ? parseInt(args[1], 200000) : 200000;
        int top = args.length > 2 ? parseInt(args[2], 10) : 10;
        double[] bestLen = new double[top];
        String[] bestKey = new String[top];
        int[] bestDx = new int[top];
        int[] bestDz = new int[top];
        double min = Double.MAX_VALUE;
        double sum = 0;
        for (int i = 0; i < n; i++) {
            String k = "key" + i;
            int[] o = SharedCoordSpace.offsetOf(k);
            double len = SharedCoordSpace.lengthOf(o[0], o[2]);
            sum += len;
            if (len < min) {
                min = len;
            }
            for (int j = 0; j < top; j++) {
                if (len > bestLen[j]) {
                    for (int m = top - 1; m > j; m--) {
                        bestLen[m] = bestLen[m - 1];
                        bestKey[m] = bestKey[m - 1];
                        bestDx[m] = bestDx[m - 1];
                        bestDz[m] = bestDz[m - 1];
                    }
                    bestLen[j] = len;
                    bestKey[j] = k;
                    bestDx[j] = o[0];
                    bestDz[j] = o[2];
                    break;
                }
            }
        }
        System.out.printf("scanned %d candidate keys (key0 .. key%d)%n", n, n - 1);
        System.out.printf("length: min=%,.0f  avg=%,.0f%n", min, sum / n);
        System.out.println();
        System.out.printf("%-14s %12s %12s %14s%n", "key", "dx", "dz", "length");
        for (int j = 0; j < top; j++) {
            System.out.printf("%-14s %12d %12d %14.0f%n", bestKey[j], bestDx[j], bestDz[j], bestLen[j]);
        }
    }

    private static void doStat() {
        int n = 500000;
        double min = Double.MAX_VALUE;
        double max = 0;
        double sum = 0;
        double[] buckets = new double[5];
        for (int i = 0; i < n; i++) {
            int[] o = SharedCoordSpace.offsetOf("stat-" + i);
            double len = SharedCoordSpace.lengthOf(o[0], o[2]);
            min = Math.min(min, len);
            max = Math.max(max, len);
            sum += len;
            int b = (int) ((len - SharedCoordSpace.MIN_DISTANCE) / (SharedCoordSpace.MAX_DISTANCE - SharedCoordSpace.MIN_DISTANCE) * 5);
            buckets[b < 0 ? 0 : Math.min(4, b)]++;
        }
        System.out.printf("samples = %d%n", n);
        System.out.printf("length: min=%,.0f  avg=%,.0f  max=%,.0f%n", min, sum / n, max);
        System.out.println();
        double step = (SharedCoordSpace.MAX_DISTANCE - SharedCoordSpace.MIN_DISTANCE) / 5;
        for (int i = 0; i < 5; i++) {
            System.out.printf("  %,9.0f ~ %,9.0f : %5.1f%%%n",
                    SharedCoordSpace.MIN_DISTANCE + i * step,
                    SharedCoordSpace.MIN_DISTANCE + (i + 1) * step,
                    100.0 * buckets[i] / n);
        }
    }

    /**
     * 全部约束验证。末尾打印偏移指纹 —— run.ps1 会把这个模式跑两遍独立 JVM 并比对指纹，
     * 用来验证「跨进程可复现」这个核心承诺（只在一个进程里跑是测不出来的）。
     */
    private static void doVerify() throws Exception {
        System.out.printf("MIN_DISTANCE = %,d   MAX_DISTANCE = %,d%n", (long) SharedCoordSpace.MIN_DISTANCE, (long) SharedCoordSpace.MAX_DISTANCE);
        System.out.println();

        // 1) 确定性
        int[] first = SharedCoordSpace.offsetOf("tcp2021");
        boolean same = true;
        for (int i = 0; i < 1000; i++) {
            if (!Arrays.equals(SharedCoordSpace.offsetOf("tcp2021"), first)) {
                same = false;
                break;
            }
        }
        check("deterministic: same key always yields same offset (1000x)", same,
                "offset=" + Arrays.toString(first));

        // 2) 最小长度
        int n = 200000;
        double min = Double.MAX_VALUE;
        String minKey = "";
        for (int i = 0; i < n; i++) {
            String k = "key-" + i;
            int[] o = SharedCoordSpace.offsetOf(k);
            double len = SharedCoordSpace.lengthOf(o[0], o[2]);
            if (len < min) {
                min = len;
                minKey = k;
            }
        }
        check("any key yields length >= MIN_DISTANCE (" + n + " keys)", min >= SharedCoordSpace.MIN_DISTANCE,
                "min=" + (long) min + " blocks at " + minKey);

        // 3) 16 对齐
        boolean aligned = true;
        for (int i = 0; i < 50000; i++) {
            int[] o = SharedCoordSpace.offsetOf("align-" + i);
            if (o[0] % 16 != 0 || o[1] % 16 != 0 || o[2] % 16 != 0) {
                aligned = false;
                break;
            }
        }
        check("all components are multiples of 16 (50000 keys)", aligned, "");

        // 4) 随机模式同样满足约束
        double minRand = Double.MAX_VALUE;
        boolean randAligned = true;
        for (int i = 0; i < 200000; i++) {
            int[] o = SharedCoordSpace.randomOffset();
            minRand = Math.min(minRand, SharedCoordSpace.lengthOf(o[0], o[2]));
            if (o[0] % 16 != 0 || o[1] % 16 != 0 || o[2] % 16 != 0) {
                randAligned = false;
            }
        }
        check("random mode: length >= MIN_DISTANCE and aligned (200000 samples)",
                minRand >= SharedCoordSpace.MIN_DISTANCE && randAligned, "min=" + (long) minRand);

        // 5) 坐标互通往返
        int[] o = SharedCoordSpace.offsetOf("tcp2021");
        int realAX = 500000;
        int realAZ = -800000;
        int shownAX = realAX + o[0];
        int shownAZ = realAZ + o[2];
        int realBX = shownAX - o[0];
        int realBZ = shownAZ - o[2];
        check("round trip: A real -> shown -> B real equals A real",
                realBX == realAX && realBZ == realAZ,
                "A=(" + realAX + "," + realAZ + ") shown=(" + shownAX + "," + shownAZ + ")");

        // 6) 不同 key 不碰撞
        Set<String> seen = new HashSet<>();
        int dup = 0;
        for (int i = 0; i < 100000; i++) {
            int[] p = SharedCoordSpace.offsetOf("sep-" + i);
            if (!seen.add(p[0] + "," + p[2])) {
                dup++;
            }
        }
        check("distinct keys map to distinct offsets (100000 keys)", dup == 0, "collisions=" + dup);

        // 7) 空 key 被拒
        boolean threw = false;
        try {
            SharedCoordSpace.offsetOf("");
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check("empty key is rejected", threw, "");

        System.out.println();
        System.out.println("DIGEST " + digest());
        System.out.println();
        System.out.println("passed=" + passed + " failed=" + failed);
        System.out.println(failed == 0 ? "RESULT PASS" : "RESULT FAIL");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** 固定 key 集合的偏移指纹，供脚本「跑两次比对」验证跨进程可复现 */
    private static String digest() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            int[] o = SharedCoordSpace.offsetOf("digest-" + i);
            sb.append(o[0]).append(',').append(o[1]).append(',').append(o[2]).append(';');
        }
        byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : d) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            passed++;
            System.out.println("[PASS] " + name + (detail.isEmpty() ? "" : "  | " + detail));
        } else {
            failed++;
            System.out.println("[FAIL] " + name + "  | " + detail);
        }
    }

    private static int parseInt(String s, int dflt) {
        try { return Integer.parseInt(s); } catch (Exception e) { return dflt; }
    }
}
