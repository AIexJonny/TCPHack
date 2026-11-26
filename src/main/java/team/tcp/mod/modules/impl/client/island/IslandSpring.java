// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/client/island/IslandSpring.java
package team.tcp.mod.modules.impl.client.island;

/**
 * 一维弹簧（半隐式欧拉积分）。
 *
 * <p>为什么不用缓动函数：缓动是「给定时长走完固定路程」，路程一变就要重设时长，
 * 连续换卡时会明显顿挫。弹簧只看当前值和目标值，目标随时变都平滑，
 * 而且带一点回弹时更有「果冻感」——这正是灵动岛的灵动来源。
 *
 * <p>无分配、无锁，只允许渲染线程访问。
 */
public final class IslandSpring {

    /** 单帧最大步长。切窗口 / 断点调试时 dt 会突然变得很大，不夹住积分会直接发散。 */
    private static final float MAX_STEP = 0.05f;

    private final float stiffness;
    private final float damping;

    private float value;
    private float velocity;
    private float target;

    public IslandSpring(float initial, float stiffness) {
        this(initial, stiffness, 1.0f);
    }

    /**
     * @param stiffness 劲度系数，越大越快
     * @param bounce    阻尼倍率：1.0 = 临界阻尼（不过冲），&lt;1 会回弹几下
     */
    public IslandSpring(float initial, float stiffness, float bounce) {
        this.value = initial;
        this.target = initial;
        this.stiffness = stiffness;
        this.damping = 2.0f * (float) Math.sqrt(stiffness) * bounce;
    }

    public void setTarget(float target) {
        this.target = target;
    }

    public float getTarget() {
        return this.target;
    }

    public float get() {
        return this.value;
    }

    /** 直接落到某个值（初始化用），避免开局从 0 弹一下 */
    public void snap(float v) {
        this.value = v;
        this.target = v;
        this.velocity = 0.0f;
    }

    /** 给一个瞬时冲量，用于「弹一下」 */
    public void kick(float impulse) {
        this.velocity += impulse;
    }

    /** 推进一帧并返回当前值 */
    public float update(float dt) {
        if (dt <= 0.0f) {
            return this.value;
        }
        if (dt > MAX_STEP) {
            dt = MAX_STEP;
        }
        float accel = (this.target - this.value) * this.stiffness - this.velocity * this.damping;
        this.velocity += accel * dt;
        this.value += this.velocity * dt;
        // 收敛判定：不夹住的话会永远在目标附近做无意义的浮点抖动
        if (Math.abs(this.target - this.value) < 0.0005f && Math.abs(this.velocity) < 0.005f) {
            this.value = this.target;
            this.velocity = 0.0f;
        }
        return this.value;
    }
}
