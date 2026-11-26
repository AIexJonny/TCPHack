// F:/TCPHack/src/main/java/team/tcp/api/utils/combat/BounceSpearLogic.java
package team.tcp.api.utils.combat;

/**
 * 回弹矛（BounceSpear）的纯计算内核。
 *
 * <p>这里只放「能在没有 MC 运行时的情况下单测」的数学与时钟：
 * 冲击向量、眼睛到碰撞箱的距离、回弹（setback）等待窗口。
 * 模块本体只负责取值、发包与状态机的时序，不在这里重复算数。
 *
 * <p>设计要点：
 * <ul>
 *   <li>{@link #compute} 返回的向量长度恒等于 {@code speed}（误差 &lt; 1e-9），
 *       因此「冲击速度」滑条就是真实的每刻位移，不会因为下压分量而偷偷变大；</li>
 *   <li>目标与自己重合、参数含 NaN/Infinity 时返回 {@code null}，调用方必须跳过本轮，
 *       而不是发出一个方向未定义的位移包（那会让服务端直接判定瞬移异常）；</li>
 *   <li>{@link SetbackClock} 用 {@code System.currentTimeMillis()} 的时间轴，
 *       不依赖 tick，因此能在低 TPS、单机暂停等情况下给出稳定的「多久没回弹」结论。</li>
 * </ul>
 */
public final class BounceSpearLogic {

    /** 单刻位移的硬上限（格/刻）。再大就不是「高速」而是「瞬移」，必被踢。 */
    public static final double MAX_SPEED = 8.0;

    private static final double EPS = 1.0E-6;

    private BounceSpearLogic() {
    }

    /** 一次冲击：位移向量（格/刻）与它的标量长度。 */
    public record Burst(double x, double y, double z, double speed) {

        public double length() {
            return Math.sqrt(this.x * this.x + this.y * this.y + this.z * this.z);
        }

        /** 水平分量长度，调试输出用。 */
        public double horizontal() {
            return Math.sqrt(this.x * this.x + this.z * this.z);
        }
    }

    /**
     * 计算从 {@code from} 指向 {@code to} 的冲击向量。
     *
     * @param downBias 额外的向下分量（归一化方向的 y 减去它），用来制造 fallDistance 以触发暴击判定
     * @return 长度为 {@code min(speed, MAX_SPEED)} 的向量；输入非法或目标重合时返回 {@code null}
     */
    public static Burst compute(double fx, double fy, double fz,
                                double tx, double ty, double tz,
                                double speed, double downBias) {
        if (!finite(fx, fy, fz, tx, ty, tz, speed, downBias)) {
            return null;
        }
        if (speed <= 0.0) {
            return new Burst(0.0, 0.0, 0.0, 0.0);
        }
        double dx = tx - fx;
        double dy = ty - fy;
        double dz = tz - fz;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < EPS) {
            return null;
        }
        double nx = dx / len;
        double ny = dy / len - downBias;
        double nz = dz / len;
        double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nl < EPS) {
            return null;
        }
        double sp = clamp(speed, 0.0, MAX_SPEED);
        return new Burst(nx / nl * sp, ny / nl * sp, nz / nl * sp, sp);
    }

    /** 眼睛到 AABB 最近点的距离，与 {@code MathUtil.getClosestPointToBox} 同口径。 */
    public static double eyeToBox(double ex, double ey, double ez,
                                  double minX, double minY, double minZ,
                                  double maxX, double maxY, double maxZ) {
        double cx = clamp(ex, minX, maxX);
        double cy = clamp(ey, minY, maxY);
        double cz = clamp(ez, minZ, maxZ);
        double dx = ex - cx;
        double dy = ey - cy;
        double dz = ez - cz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public static double clamp(double value, double min, double max) {
        if (value < min) {
            return min;
        }
        return value > max ? max : value;
    }

    public static boolean finite(double... values) {
        for (double value : values) {
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 回弹等待窗口：发出冲击后开始计时，收到 {@code PlayerPositionLookS2CPacket} 即视为「拉回成功」。
     * 超时即判定「服务端没有因为这次位移把我们拉回」——通常意味着冲击不够大或不在滑翔状态，
     * 由模块累计失败次数并提示业主调参。
     */
    public static final class SetbackClock {

        private long waitingSince;
        private long lastSetbackAt = -1L;
        private boolean waiting;

        public void arm(long now) {
            this.waiting = true;
            this.waitingSince = now;
        }

        public void onSetback(long now) {
            this.lastSetbackAt = now;
            this.waiting = false;
        }

        public boolean waiting() {
            return this.waiting;
        }

        public void clear() {
            this.waiting = false;
        }

        public boolean timedOut(long now, long windowMs) {
            return this.waiting && now - this.waitingSince >= windowMs;
        }

        /** 距离上次真实回弹过了多少毫秒；从没回过则返回 -1。 */
        public long sinceLastSetback(long now) {
            return this.lastSetbackAt < 0L ? -1L : now - this.lastSetbackAt;
        }

        /** 本轮已经等了多久（毫秒）；未在等待时返回 -1。 */
        public long waited(long now) {
            return this.waiting ? now - this.waitingSince : -1L;
        }
    }
}
