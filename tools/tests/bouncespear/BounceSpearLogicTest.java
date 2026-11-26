// F:/TCPHack/tools/tests/bouncespear/BounceSpearLogicTest.java
import team.tcp.api.utils.combat.BounceSpearLogic;

/**
 * BounceSpearLogic 的离线回归：不依赖 Minecraft 运行时。
 * 编译：javac -encoding UTF-8 -d build/tmp/bstest tools/tests/bouncespear/BounceSpearLogicTest.java src/main/java/team/tcp/api/utils/combat/BounceSpearLogic.java
 */
public final class BounceSpearLogicTest {

    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        burstKeepsMagnitude();
        burstBiasPointsDown();
        burstRejectsDegenerateInput();
        burstClampsSpeed();
        eyeToBoxMetric();
        setbackClockFlow();
        burstReducesReach();
        System.out.println();
        System.out.println("PASS=" + passed + " FAIL=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void burstKeepsMagnitude() {
        BounceSpearLogic.Burst b = BounceSpearLogic.compute(0.0, 64.0, 0.0, 3.0, 64.0, 0.0, 1.2, 0.0);
        check("水平冲击长度等于设定速度", b != null && near(b.length(), 1.2, 1.0E-9));
        check("水平冲击 x 为正", b != null && near(b.x(), 1.2, 1.0E-9));
        check("水平冲击 y 为零", b != null && Math.abs(b.y()) < 1.0E-9);
    }

    private static void burstBiasPointsDown() {
        BounceSpearLogic.Burst plain = BounceSpearLogic.compute(0.0, 64.0, 0.0, 3.0, 64.0, 0.0, 1.2, 0.0);
        BounceSpearLogic.Burst bias = BounceSpearLogic.compute(0.0, 64.0, 0.0, 3.0, 64.0, 0.0, 1.2, 0.35);
        check("下压后长度仍是设定速度", bias != null && near(bias.length(), 1.2, 1.0E-9));
        check("下压后 y 为负", bias != null && bias.y() < 0.0);
        check("下压后竖直分量变大", bias != null && Math.abs(bias.y()) > Math.abs(plain.y()));
        check("下压后水平分量变小", bias != null && bias.x() < plain.x());
    }

    private static void burstRejectsDegenerateInput() {
        check("目标与自己重合返回 null", BounceSpearLogic.compute(1, 2, 3, 1, 2, 3, 1.0, 0.2) == null);
        check("NaN 输入返回 null", BounceSpearLogic.compute(Double.NaN, 2, 3, 1, 2, 3, 1.0, 0.2) == null);
        check("Infinity 输入返回 null", BounceSpearLogic.compute(1, 2, 3, Double.POSITIVE_INFINITY, 2, 3, 1.0, 0.2) == null);
        BounceSpearLogic.Burst zero = BounceSpearLogic.compute(1, 2, 3, 1, 2, 5, 0.0, 0.2);
        check("速度 0 返回零向量", zero != null && zero.length() == 0.0);
    }

    private static void burstClampsSpeed() {
        BounceSpearLogic.Burst b = BounceSpearLogic.compute(0, 0, 0, 1, 0, 0, 100.0, 0.0);
        check("超速被夹到 MAX_SPEED", b != null && near(b.length(), BounceSpearLogic.MAX_SPEED, 1.0E-9));
    }

    private static void eyeToBoxMetric() {
        check("眼睛在箱内距离为 0",
            near(BounceSpearLogic.eyeToBox(3.5, 64.5, 0.5, 3.0, 64.0, 0.0, 4.0, 65.0, 1.0), 0.0, 1.0E-12));
        check("正前方 3 格距离为 3",
            near(BounceSpearLogic.eyeToBox(0.0, 0.5, 0.5, 3.0, 0.0, 0.0, 4.0, 1.0, 1.0), 3.0, 1.0E-12));
        check("斜上方按最近点计算",
            near(BounceSpearLogic.eyeToBox(0.0, 3.0, 0.0, 3.0, 0.0, 0.0, 4.0, 1.0, 1.0), Math.sqrt(9.0 + 4.0), 1.0E-9));
    }

    private static void setbackClockFlow() {
        BounceSpearLogic.SetbackClock clock = new BounceSpearLogic.SetbackClock();
        check("初始不等待", !clock.waiting());
        check("初始超时判定为假", !clock.timedOut(1_000L, 400L));
        clock.arm(1_000L);
        check("arm 之后进入等待", clock.waiting());
        check("窗口内不算超时", !clock.timedOut(1_399L, 400L));
        check("窗口到点算超时", clock.timedOut(1_400L, 400L));
        check(" waited 返回已等时长", clock.waited(1_250L) == 250L);
        clock.onSetback(1_500L);
        check("回弹后退出等待", !clock.waiting());
        check("回弹后再问超时为假", !clock.timedOut(9_999L, 400L));
        check("sinceLastSetback 正常", clock.sinceLastSetback(1_700L) == 200L);
        BounceSpearLogic.SetbackClock fresh = new BounceSpearLogic.SetbackClock();
        check("从未回弹返回 -1", fresh.sinceLastSetback(5_000L) == -1L);
    }

    private static void burstReducesReach() {
        double eyeX = 0.0;
        double targetMinX = 3.0;
        double before = BounceSpearLogic.eyeToBox(eyeX, 0.5, 0.5, targetMinX, 0.0, 0.0, 4.0, 1.0, 1.0);
        BounceSpearLogic.Burst b = BounceSpearLogic.compute(eyeX, 0.5, 0.5, 3.5, 0.5, 0.5, 1.2, 0.0);
        double after = BounceSpearLogic.eyeToBox(eyeX + b.x(), 0.5 + b.y(), 0.5 + b.z(),
            targetMinX, 0.0, 0.0, 4.0, 1.0, 1.0);
        check("向目标冲击后距离变小", after < before);
        check("距离减少量约等于冲击长度", near(before - after, 1.2, 1.0E-9));
    }

    private static boolean near(double a, double b, double eps) {
        return Math.abs(a - b) <= eps;
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("PASS  " + name);
        } else {
            failed++;
            System.out.println("FAIL  " + name);
        }
    }
}
