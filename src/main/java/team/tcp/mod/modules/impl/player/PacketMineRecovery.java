// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/player/PacketMineRecovery.java
package team.tcp.mod.modules.impl.player;

import java.util.function.BiConsumer;

/** 只规划两个现有目标的恢复顺序，不引入重试或额外等待。 */
final class PacketMineRecovery {
    enum Action { START, STOP }

    private PacketMineRecovery() { }

    static <T> boolean canFinish(T expected, T current, long expectedAttempt, long currentAttempt, boolean paused) {
        return expectedAttempt == currentAttempt && expected != null && expected.equals(current) && !paused;
    }

    static <T> void resume(T primary, T secondary, BiConsumer<T, Action> send) {
        // STOP 把副目标放入服务端 failedToMine 槽；最后 START 必须属于主目标。
        if (secondary != null) {
            send.accept(secondary, Action.START);
            send.accept(secondary, Action.STOP);
        }
        if (primary != null) send.accept(primary, Action.START);
    }
}
