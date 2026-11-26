// F:/TCPHack/src/main/java/team/tcp/core/impl/FPSManager.java
package team.tcp.core.impl;

/**
 * 帧率统计：最近 1 秒内记录到的帧数（滑动窗口）。
 *
 * <p><b>为什么改写成环形数组</b>：旧实现是 {@code List<Long> records}，
 * 每帧 {@code add(System.currentTimeMillis())} 都要把 long 装箱成 Long —— 250 FPS 下
 * 每秒 250 次无谓分配，而且 {@code getFps()} 里的 {@code removeIf} 每次调用都要遍历整个列表。
 * 现在：定长 long 数组 + 头指针，零分配；读数 50ms 缓存一次，
 * {@code AnimateUtil.deltaTime()} 这种一帧问好几遍的地方不再重复扫描。
 */
public class FPSManager {

    /** 一秒内的最大可记录帧数：正常上限 1000，留一半余量 */
    private static final int CAPACITY = 2048;

    private final long[] stamps = new long[CAPACITY];
    private int head;
    private int size;

    private long cachedAt;
    private int cachedFps;

    public void record() {
        this.stamps[this.head] = System.currentTimeMillis();
        this.head = (this.head + 1) % CAPACITY;
        if (this.size < CAPACITY) {
            ++this.size;
        }
    }

    /** 最近 1 秒的帧数；结果按 50ms 缓存，反复调用几乎零成本。 */
    public int getFps() {
        long now = System.currentTimeMillis();
        if (now - this.cachedAt < 50L) {
            return this.cachedFps;
        }
        long cutoff = now - 1000L;
        int count = 0;
        // 从最新的一笔往回数，遇到超出窗口的就停 —— 数组本身按时间有序
        for (int i = 0; i < this.size; ++i) {
            int index = (this.head - 1 - i + CAPACITY * 2) % CAPACITY;
            if (this.stamps[index] <= cutoff) {
                break;
            }
            ++count;
        }
        this.cachedFps = count;
        this.cachedAt = now;
        return count;
    }
}
