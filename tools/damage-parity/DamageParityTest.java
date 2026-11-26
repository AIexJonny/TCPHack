// F:/TCPHack/tools/damage-parity/DamageParityTest.java
// 独立运行（不依赖 Minecraft）：把「我们的爆炸伤害公式」和「参考实现的公式」放在同一批输入上对拍。
//
// 为什么要有它（docs/水晶开发文档.md R8）：伤害模型只要差一点，同一场景就会做出相反的放置决策。
// 两边公式都是纯函数，唯一的差别在"有没有取整"这种细节上 —— 靠肉眼读代码很容易看漏，
// 必须用穷举把差异逼出来。
//
// 公式来源：
//   我们   DamageUtils.explosionDamage  (api/utils/math/DamageUtils.java:75-84)
//   参考   Class_1323.method_2          (子代理 B 报告 1.2 节，逐行对照过)
//
// 只比较"护甲减免之前"的原始伤害：两边的护甲/保护/抗性链路用的是同一套 vanilla 函数，
// 会在相减时抵消，混进来只会掩盖真正的差异。
//
// 用法: java tools/damage-parity/DamageParityTest.java

import java.util.Locale;

public final class DamageParityTest {

    /** 末影水晶：真实威力 6.0，公式里的半径 = 威力 × 2 = 12（两边一致） */
    private static final double RADIUS = 12.0;

    /** 我们的实现：注意 (int) 截断 */
    static double ours(double distance, double exposure) {
        if (distance > RADIUS) {
            return 0.0;
        }
        double impact = (1.0 - distance / RADIUS) * exposure;
        return (double) (int) ((impact * impact + impact) / 2.0 * 7.0 * RADIUS + 1.0);
    }

    /** 参考实现：公式相同，但不截断 */
    static double reference(double distance, double exposure) {
        double normalized = distance / RADIUS;
        if (normalized > 1.0) {
            return 0.0;
        }
        double q = (1.0 - normalized) * exposure;
        return (q * q + q) / 2.0 * 7.0 * RADIUS + 1.0;
    }

    public static void main(String[] args) {
        // 常见决策阈值：参考实现里出现过的那几个常量
        double[] thresholds = {5.0, 6.0, 8.0, 10.0, 12.0, 15.0, 20.0};
        int[] crossings = new int[thresholds.length];

        double maxDiff = 0.0;
        double sumDiff = 0.0;
        int cases = 0;
        int differing = 0;
        double worstDistance = 0.0;
        double worstExposure = 0.0;

        for (int di = 0; di <= 240; ++di) {
            double distance = di * 0.05;                 // 0 ~ 12，步长 0.05
            for (int ei = 0; ei <= 100; ++ei) {
                double exposure = ei * 0.01;             // 0 ~ 1，步长 0.01
                double a = ours(distance, exposure);
                double b = reference(distance, exposure);
                double diff = Math.abs(a - b);
                ++cases;
                sumDiff += diff;
                if (diff > 1e-9) {
                    ++differing;
                }
                if (diff > maxDiff) {
                    maxDiff = diff;
                    worstDistance = distance;
                    worstExposure = exposure;
                }
                for (int t = 0; t < thresholds.length; ++t) {
                    // 一边过阈值、另一边没过 —— 这才是会翻转决策的情况
                    if ((a >= thresholds[t]) != (b >= thresholds[t])) {
                        ++crossings[t];
                    }
                }
            }
        }

        System.out.println("=== 对拍范围 ===");
        System.out.printf(Locale.ROOT, "  距离 0~12 步长 0.05，暴露度 0~1 步长 0.01，共 %d 组%n", cases);
        System.out.println();

        System.out.println("=== 结果 ===");
        System.out.printf(Locale.ROOT, "  完全相同的组数      : %d / %d (%.2f%%)%n", cases - differing, cases, 100.0 * (cases - differing) / cases);
        System.out.printf(Locale.ROOT, "  有差异的组数        : %d%n", differing);
        System.out.printf(Locale.ROOT, "  平均绝对差          : %.4f%n", sumDiff / cases);
        System.out.printf(Locale.ROOT, "  最大绝对差          : %.4f  (距离 %.2f, 暴露度 %.2f)%n", maxDiff, worstDistance, worstExposure);
        System.out.println();

        System.out.println("=== 会翻转决策的组数（一边过阈值、另一边没过） ===");
        for (int t = 0; t < thresholds.length; ++t) {
            System.out.printf(Locale.ROOT, "  阈值 %5.1f : %6d 组%s%n", thresholds[t], crossings[t],
                    crossings[t] > 0 ? "   <-- 会导致放 / 不放结论相反" : "");
        }
        System.out.println();

        System.out.println("=== 差异的形状（固定暴露度 1.0，扫距离） ===");
        System.out.printf(Locale.ROOT, "  %-8s %-12s %-12s %s%n", "距离", "我们", "参考", "差");
        for (double d = 0.0; d <= 12.0; d += 1.0) {
            System.out.printf(Locale.ROOT, "  %-8.2f %-12.2f %-12.2f %.2f%n", d, ours(d, 1.0), reference(d, 1.0), reference(d, 1.0) - ours(d, 1.0));
        }
    }
}
