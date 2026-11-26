// F:/TCPHack/src/main/java/team/tcp/api/utils/PerfMeter.java
package team.tcp.api.utils;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;

/**
 * 极轻量的性能计数器：帧时间、我们自己的 HUD 渲染耗时、GC 次数/耗时。
 *
 * <p>用来回答「帧率为什么波动」这类问题：<b>先分辨是谁的锅</b>。
 * <ul>
 *   <li>帧时间最大值远高于平均值 → 有卡顿尖峰（GC / 后台线程 / 服务端突发包）；</li>
 *   <li>我们 HUD 的毫秒数占比高 → 是客户端 HUD（灵动岛模糊、文字、ESP）在吃预算；</li>
 *   <li>GC 每秒好几次且耗时以毫秒计 → 分配churn 引起的锯齿状掉帧；</li>
 *   <li>三者都正常但帧时间仍高 → 问题在世界渲染/驱动/服务端，不在本模组。</li>
 * </ul>
 *
 * <p>全部按「累加 + 每秒结算一次」实现：每帧只做几次 long 运算，<b>不分配对象</b>，
 * 也不格式化字符串（格式化只在诊断叠层真正绘制时做一次）。
 */
public final class PerfMeter {

    private static long lastFrameNanos;
    private static long windowStartNanos;
    private static int framesInWindow;

    private static float frameMsSum;
    private static float frameMsMax;
    private static float hudMsSum;
    private static float hudMsMax;

    /** 每秒结算后的读数 */
    private static float fps;
    private static float frameMsAvg;
    private static float frameMsPeak;
    private static float hudMsAvg;
    private static float hudMsPeak;
    private static long gcCountPerSec;
    private static long gcMsPerSec;

    private static long lastGcCount = -1L;
    private static long lastGcMs;

    private PerfMeter() {
    }

    /** 每帧开头调用一次（挂在既有的 GameRenderer 钩子上） */
    public static void onFrame() {
        long now = System.nanoTime();
        if (lastFrameNanos != 0L) {
            float ms = (now - lastFrameNanos) / 1.0E6f;
            // 传送/切维度会造成几百毫秒的假尖峰，滤掉
            if (ms < 250.0f) {
                frameMsSum += ms;
                if (ms > frameMsMax) {
                    frameMsMax = ms;
                }
            }
        }
        lastFrameNanos = now;
        if (windowStartNanos == 0L) {
            windowStartNanos = now;
        }
        ++framesInWindow;
        if (now - windowStartNanos >= 1_000_000_000L) {
            settle(now);
        }
    }

    /** 我们自己的 HUD（ModuleManager.onRender2D）这一帧花掉的纳秒 */
    public static void recordHud(long nanos) {
        float ms = nanos / 1.0E6f;
        hudMsSum += ms;
        if (ms > hudMsMax) {
            hudMsMax = ms;
        }
    }

    private static void settle(long now) {
        float seconds = (now - windowStartNanos) / 1.0E9f;
        if (seconds <= 0.0f) {
            seconds = 1.0f;
        }
        int frames = framesInWindow;
        fps = frames / seconds;
        frameMsAvg = frames > 0 ? frameMsSum / frames : 0.0f;
        frameMsPeak = frameMsMax;
        hudMsAvg = frames > 0 ? hudMsSum / frames : 0.0f;
        hudMsPeak = hudMsMax;

        // GC 每秒增量：只在这里读 MXBean，避免每帧访问管理接口
        try {
            List<GarbageCollectorMXBean> beans = ManagementFactory.getGarbageCollectorMXBeans();
            long count = 0L;
            long time = 0L;
            for (int i = 0; i < beans.size(); ++i) {
                GarbageCollectorMXBean bean = beans.get(i);
                long c = bean.getCollectionCount();
                long t = bean.getCollectionTime();
                if (c > 0L) {
                    count += c;
                }
                if (t > 0L) {
                    time += t;
                }
            }
            if (lastGcCount >= 0L) {
                gcCountPerSec = count - lastGcCount;
                gcMsPerSec = time - lastGcMs;
            }
            lastGcCount = count;
            lastGcMs = time;
        } catch (Throwable ignored) {
            // 管理接口不可用不影响主流程
        }

        windowStartNanos = now;
        framesInWindow = 0;
        frameMsSum = 0.0f;
        frameMsMax = 0.0f;
        hudMsSum = 0.0f;
        hudMsMax = 0.0f;
    }

    public static float fps() {
        return fps;
    }

    public static float frameMsAvg() {
        return frameMsAvg;
    }

    public static float frameMsPeak() {
        return frameMsPeak;
    }

    public static float hudMsAvg() {
        return hudMsAvg;
    }

    public static float hudMsPeak() {
        return hudMsPeak;
    }

    public static long gcCountPerSec() {
        return gcCountPerSec;
    }

    public static long gcMsPerSec() {
        return gcMsPerSec;
    }
}
