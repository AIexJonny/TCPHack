// F:/TCPHack/src/main/java/team/tcp/api/utils/math/SharedCoordSpace.java
package team.tcp.api.utils.math;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 共享伪装坐标系 —— 「同 key 坐标互通」的纯算法实现。
 *
 * <p><b>设计约束（改动前务必读完）</b>：
 * <ol>
 *   <li><b>偏移只能由 key 决定</b>，绝不允许掺入任何「客户端本地设置」或「玩家当前位置」。
 *       只要掺进一样，同 key 的两台机器就会算出不同偏移，共享坐标系立刻失效。</li>
 *   <li><b>必须用 {@link Random} 而不是 {@link ThreadLocalRandom} 做 key 推导</b>：
 *       {@code java.util.Random} 的算法在 Javadoc 里有明确规范，种子相同时跨 JVM、跨版本结果完全一致；
 *       {@code ThreadLocalRandom} 不保证可复现。</li>
 *   <li><b>偏移必须是 16 的整数倍</b>：只有这样「区块坐标 = 方块坐标 >> 4」才依然整除，
 *       HUD 与 F3 的 Chunk 行、以及区块内偏移才不会自相矛盾。</li>
 * </ol>
 *
 * <p><b>互通原理</b>：真实坐标 + 偏移 = 屏幕显示值。同 key 的人偏移相同，
 * 所以 A 把「自己屏幕上的数字」报给 B，B 走到「自己屏幕也显示该数字」的位置，
 * 实际就恰好站在 A 的真实坐标上。
 *
 * <p>本类刻意<b>不依赖任何 Minecraft 类</b>，好让 {@code tools/coord-test/} 下的测试脚本
 * 直接编译真实代码来验证（复制一份算法去测是会漂移的）。
 */
public final class SharedCoordSpace {
    /**
     * 偏移向量的水平长度下限（格）。
     * 刻意定到 500 万：业主服务器上基地常在几十万到上百万格外，偏移只有几千到几万等于没混淆。
     */
    public static final double MIN_DISTANCE = 5000000.0;

    /** 偏移向量的水平长度上限（格）。取 2000 万，留出「显示值仍在世界边界内」的余量 */
    public static final double MAX_DISTANCE = 20000000.0;

    private SharedCoordSpace() {
    }

    /**
     * 把共享密钥映射成稳定的 64 位种子。
     * 用 SHA-256 而不是 {@code String.hashCode()}：后者只有 32 位且碰撞容易构造，
     * 不同 key 撞出同一组偏移会让两个无关群体共用坐标系。
     */
    public static long seedOf(String key) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("key must not be empty");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(digest).getLong();
        }
        catch (Exception e) {
            // SHA-256 在所有 JVM 上必然存在；真出意外才退化到 hashCode（它同样跨 JVM 稳定）
            return key.hashCode();
        }
    }

    /**
     * 由 key 确定性推导偏移。
     *
     * @return {@code [dx, dy, dz]}，单位格；dx/dz 水平长度恒 &gt;= {@link #MIN_DISTANCE}，
     *         且三者都是 16 的整数倍
     */
    public static int[] offsetOf(String key) {
        return generate(new Random(seedOf(key)));
    }

    /** 随机模式（未设 key）用的偏移。同样满足 16 对齐与最小长度约束 */
    public static int[] randomOffset() {
        return generate(ThreadLocalRandom.current());
    }

    /** 两个模式共用同一套算法，保证「16 对齐」「距离下限」等约束行为完全一致 */
    private static int[] generate(Random random) {
        double angle = random.nextDouble() * Math.PI * 2.0;
        double distance = MIN_DISTANCE + random.nextDouble() * (MAX_DISTANCE - MIN_DISTANCE);
        int dx = roundTo16(Math.cos(angle) * distance);
        int dz = roundTo16(Math.sin(angle) * distance);
        // 取整到 16 最多让长度少 ~11 格。距离恰好贴近下限时会被压到 MIN 以下，
        // 必须向外补齐 —— 否则「任意 key 都 >= 500 万」这个承诺不成立。
        while (lengthSquared(dx, dz) < (long)(MIN_DISTANCE * MIN_DISTANCE)) {
            if (Math.abs(dx) >= Math.abs(dz)) {
                dx += dx >= 0 ? 16 : -16;
            } else {
                dz += dz >= 0 ? 16 : -16;
            }
        }
        // 用单参 nextInt(9) 而不用 (origin,bound) 重载：前者在 java.util.Random 里是规范行为，可复现
        int dy = (random.nextInt(9) - 4) * 16;
        return new int[]{dx, dy, dz};
    }

    /** 水平长度（格） */
    public static double lengthOf(int dx, int dz) {
        return Math.sqrt((double)lengthSquared(dx, dz));
    }

    private static long lengthSquared(int dx, int dz) {
        return (long)dx * dx + (long)dz * dz;
    }

    public static int roundTo16(double value) {
        return (int)Math.round(value / 16.0) * 16;
    }
}
