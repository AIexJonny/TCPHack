// F:/TCPHack/src/main/java/team/tcp/api/utils/combat/CrystalTrace.java
package team.tcp.api.utils.combat;

import net.minecraft.util.math.BlockPos;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 自动水晶的**决策遥测**。
 *
 * <p>为什么要有这个类：自动水晶的"好坏"很难用肉眼判断 —— 不卡、不炸自己、能杀人，
 * 这三项各退化一点点，实战里根本察觉不到。改决策链之前必须先有"眼睛"，
 * 否则任何改动都只是凭感觉，出问题也无法二分定位。
 *
 * <p>设计约束（见 {@code docs/水晶开发文档.md} R17）：
 * <ul>
 *   <li><b>关闭时零分配</b>：所有计数与字符串拼接都在 {@code enabled} 里短路；</li>
 *   <li>开启时每 tick 只做几次静态计数，输出**每 20 tick（1 秒）汇总一行**，
 *       而不是每次决策打一行 —— 后者会把聊天栏刷爆，反而没法看；</li>
 *   <li>{@link #detail} 打开后才输出逐次决策明细，给深挖单个场景用。</li>
 * </ul>
 *
 * <p>只允许主线程访问（水晶决策本身就在主线程）。
 */
public final class CrystalTrace {

    /** 汇总窗口：20 tick = 1 秒 */
    private static final int REPORT_TICKS = 20;
    /** 耗时采样环形缓冲长度，用来算 P95 */
    private static final int SAMPLE_SIZE = 100;

    private static Consumer<String> sink;
    private static boolean enabled;
    private static boolean detail;

    /** 原因 → 次数。用 int[] 当计数器避免每 tick 装箱 */
    private static final Map<String, int[]> COUNTERS = new LinkedHashMap<String, int[]>();
    private static final long[] SAMPLES = new long[SAMPLE_SIZE];
    private static final long[] SORTED_SAMPLES = new long[SAMPLE_SIZE];
    private static int sampleCursor;
    private static int sampleCount;

    private static long tickStartNanos;
    private static long maxNanos;
    private static int ticksInWindow;
    private static int candidates;
    private static int passed;
    private static int instantCount;
    private static long instantTotalNanos;
    private static long instantMaxNanos;

    private CrystalTrace() {
    }

    /** 由模块在启用/禁用时调用；sink 为 null 表示不再输出 */
    public static void bind(Consumer<String> sink) {
        CrystalTrace.sink = sink;
    }

    /** 由模块每 tick 同步设置；关闭时下面所有方法立即返回，不产生任何分配 */
    public static void setEnabled(boolean on, boolean verbose) {
        enabled = on;
        detail = verbose;
        if (!on) {
            COUNTERS.clear();
            sampleCount = 0;
            sampleCursor = 0;
            ticksInWindow = 0;
            candidates = 0;
            passed = 0;
            maxNanos = 0L;
            instantCount = 0;
            instantTotalNanos = instantMaxNanos = 0L;
        }
    }

    /** 独立记录生成事件快路径，不覆盖 tick 计时起点。 */
    public static void instantNanos(long elapsed) {
        if (!enabled) return;
        instantCount++;
        instantTotalNanos += Math.max(0L, elapsed);
        instantMaxNanos = Math.max(instantMaxNanos, elapsed);
    }

    public static boolean isOn() {
        return enabled;
    }

    // ==================== 每 tick ====================

    /** 决策开始。放在 tick 入口第一行。 */
    public static void begin() {
        if (!enabled) {
            return;
        }
        tickStartNanos = System.nanoTime();
    }

    /** 记录一次"为什么没做"；汇总窗口内累计每次原因 */
    public static void skip(String reason) {
        if (!enabled) {
            return;
        }
        count(reason);
    }

    /** 记录一次实际动作（place / break / instant ...） */
    public static void action(String action) {
        if (!enabled) {
            return;
        }
        count(action);
    }

    /** 扫描到一个候选点。放在候选循环体第一行即可，无需知道循环何时结束。 */
    public static void scanned() {
        if (enabled) {
            ++candidates;
        }
    }

    /** 一个候选点通过了全部门槛（即真的算过伤害）。 */
    public static void accepted() {
        if (enabled) {
            ++passed;
        }
    }

    /** 逐次决策明细（只在 detail 打开时输出） */
    public static void detail(String action, BlockPos pos, float selfDamage, float targetDamage, float threshold) {
        if (!enabled || !detail || sink == null) {
            return;
        }
        StringBuilder sb = new StringBuilder(96);
        sb.append("\u00a77[ACP] \u00a7f").append(action);
        if (pos != null) {
            sb.append(" \u00a77@ \u00a7f").append(pos.getX()).append(',').append(pos.getY()).append(',').append(pos.getZ());
        }
        sb.append(" \u00a77自伤 \u00a7f").append(round1(selfDamage));
        sb.append(" \u00a77他伤 \u00a7f").append(round1(targetDamage));
        sb.append(" \u00a77门槛 \u00a7f").append(round1(threshold));
        sink.accept(sb.toString());
    }

    /** 决策结束。放在 tick 出口（所有 return 之前都要走到，建议 try/finally）。 */
    public static void end() {
        if (!enabled) {
            return;
        }
        long took = System.nanoTime() - tickStartNanos;
        if (took > maxNanos) {
            maxNanos = took;
        }
        SAMPLES[sampleCursor] = took;
        sampleCursor = (sampleCursor + 1) % SAMPLE_SIZE;
        if (sampleCount < SAMPLE_SIZE) {
            ++sampleCount;
        }
        if (++ticksInWindow >= REPORT_TICKS) {
            report();
        }
    }

    // ==================== 输出 ====================

    private static void report() {
        if (sink == null) {
            COUNTERS.clear();
            ticksInWindow = 0;
            candidates = 0;
            passed = 0;
            maxNanos = 0L;
            instantCount = 0;
            instantTotalNanos = instantMaxNanos = 0L;
            return;
        }
        StringBuilder sb = new StringBuilder(160);
        sb.append("\u00a77[ACP/1s] ");
        if (COUNTERS.isEmpty()) {
            sb.append("\u00a78无决策");
        } else {
            boolean first = true;
            for (Map.Entry<String, int[]> entry : COUNTERS.entrySet()) {
                if (!first) {
                    sb.append(" \u00a78| ");
                }
                first = false;
                sb.append("\u00a7f").append(entry.getKey()).append("\u00a77x").append(entry.getValue()[0]);
            }
        }
        sb.append(" \u00a78// 候选 \u00a7f").append(candidates / Math.max(1, ticksInWindow))
          .append(" \u00a78通过 \u00a7f").append(passed / Math.max(1, ticksInWindow));
        sb.append(" \u00a78// 决策 均 \u00a7f").append(round2(meanNanos() / 1000.0))
          .append("\u00a78 峰 \u00a7f").append(round2(maxNanos / 1000.0)).append("\u00a78us");
        if (instantCount > 0) {
            sb.append(" Instant均 ").append(round2(instantTotalNanos / (1000.0 * instantCount)))
              .append(" 峰 ").append(round2(instantMaxNanos / 1000.0)).append("us");
        }
        System.arraycopy(SAMPLES, 0, SORTED_SAMPLES, 0, sampleCount);
        java.util.Arrays.sort(SORTED_SAMPLES, 0, sampleCount);
        sb.append(" P95 ").append(round2(percentileNanos(0.95) / 1000.0))
          .append(" P99 ").append(round2(percentileNanos(0.99) / 1000.0)).append("us");
        sink.accept(sb.toString());

        COUNTERS.clear();
        ticksInWindow = 0;
        candidates = 0;
        passed = 0;
        maxNanos = 0L;
        instantCount = 0;
        instantTotalNanos = instantMaxNanos = 0L;
    }

    private static void count(String key) {
        int[] counter = COUNTERS.get(key);
        if (counter == null) {
            COUNTERS.put(key, new int[]{1});
        } else {
            ++counter[0];
        }
    }

    // 汇总时复用固定数组，关闭遥测时不排序、不分配。
    private static long percentileNanos(double p) {
        return sampleCount == 0 ? 0L : SORTED_SAMPLES[Math.max(0, (int)Math.ceil(sampleCount * p) - 1)];
    }

    private static double meanNanos() {
        if (sampleCount == 0) {
            return 0.0;
        }
        long sum = 0L;
        for (int i = 0; i < sampleCount; ++i) {
            sum += SAMPLES[i];
        }
        return (double) sum / sampleCount;
    }

    private static String round1(float value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    private static String round2(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }
}
