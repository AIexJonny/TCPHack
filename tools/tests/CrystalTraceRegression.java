// F:/TCPHack/tools/tests/CrystalTraceRegression.java
import team.tcp.api.utils.combat.CrystalTrace;
import java.lang.reflect.*;
import java.util.*;

/** 使用真实遥测类，独立检查窗口计数、百分位和关闭行为。 */
public final class CrystalTraceRegression {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    static Field field(String name) throws Exception {
        Field f = CrystalTrace.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    public static void main(String[] args) throws Exception {
        List<String> reports = new ArrayList<>();
        CrystalTrace.bind(reports::add);
        CrystalTrace.setEnabled(true, false);
        for (int tick = 0; tick < 20; tick++) {
            CrystalTrace.begin();
            long started = field("tickStartNanos").getLong(null);
            CrystalTrace.instantNanos(1000);
            check(field("tickStartNanos").getLong(null) == started, "instant timing preserves tick start");
            for (int j = 0; j < 7; j++) CrystalTrace.scanned();
            for (int j = 0; j < 3; j++) CrystalTrace.accepted();
            CrystalTrace.end();
        }
        check(reports.size() == 1, "one report per window");
        check(reports.get(0).contains("Instant均 1.00"), "instant timing reported independently");
        check(field("instantCount").getInt(null) == 0, "instant window resets");
        check(reports.get(0).contains("候选 §f7"), "window average must be seven");
        check(reports.get(0).contains("通过 §f3"), "accepted average must be three");
        check(reports.get(0).contains("P95") && reports.get(0).contains("P99"), "percentiles reported");
        check(field("candidates").getInt(null) == 0, "window resets candidates");
        long[] sorted = (long[]) field("SORTED_SAMPLES").get(null);
        for (int i = 0; i < 100; i++) sorted[i] = i + 1;
        field("sampleCount").setInt(null, 100);
        Method percentile = CrystalTrace.class.getDeclaredMethod("percentileNanos", double.class);
        percentile.setAccessible(true);
        check((long)percentile.invoke(null, .95) == 95, "nearest-rank P95");
        check((long)percentile.invoke(null, .99) == 99, "nearest-rank P99");
        CrystalTrace.setEnabled(false, false);
        CrystalTrace.begin(); CrystalTrace.scanned(); CrystalTrace.accepted(); CrystalTrace.end();
        check(field("candidates").getInt(null) == 0, "disabled does not count");
        check(field("sampleCount").getInt(null) == 0, "disabled resets samples");
        check(reports.size() == 1, "disabled does not report");
        System.out.println("CrystalTraceRegression PASS: window averages, P95/P99, disabled path");
    }
}
