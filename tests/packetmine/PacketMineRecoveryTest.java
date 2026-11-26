// F:/TCPHack/tests/packetmine/PacketMineRecoveryTest.java
package team.tcp.mod.modules.impl.player;

import java.util.ArrayList;
import java.util.List;

/** javac 可直接执行的真实恢复逻辑回归；服务端桩按 mapped 1.21.1 的 miningPos/failedToMine 分支。 */
public final class PacketMineRecoveryTest {
    public static void main(String[] args) {
        List<String> trace = new ArrayList<>();
        PacketMineRecovery.resume("main", "second", (pos, action) -> trace.add(action + ":" + pos));
        check(trace.equals(List.of("START:second", "STOP:second", "START:main")),
                "resume must queue secondary then leave main active: " + trace);
        trace.clear();
        PacketMineRecovery.resume("main", "main", (pos, action) -> trace.add(action + ":" + pos));
        check(trace.equals(List.of("START:main", "STOP:main", "START:main")), "aliased pair must keep early STOP: " + trace);
        trace.clear();
        PacketMineRecovery.resume("main", null, (pos, action) -> trace.add(action + ":" + pos));
        check(trace.equals(List.of("START:main")), "single target must remain single");
        ServerMining server = new ServerMining();
        PacketMineRecovery.resume("main", "second", server::accept);
        server.accept("main", PacketMineRecovery.Action.STOP);
        check(server.broken.contains("main"), "primary STOP must address active miningPos");
        check("second".equals(server.failedMiningPos), "secondary must occupy delayed completion slot");
        check(!PacketMineRecovery.canFinish("old", "new", 1, 2, false), "changed target must cancel deferred STOP");
        check(!PacketMineRecovery.canFinish("main", "main", 1, 2, false), "new attempt at same position must cancel old STOP");
        check(!PacketMineRecovery.canFinish("main", "main", 1, 1, true), "using pause must cancel deferred STOP");
        check(PacketMineRecovery.canFinish("main", "main", 1, 1, false), "current attempt must finish");
        PacketMineConfirmation<String> confirmation = new PacketMineConfirmation<>();
        confirmation.track("main", "second");
        check(!confirmation.primaryAir() && !confirmation.secondaryAir(), "local prediction is not confirmation");
        confirmation.update("second", true);
        check(confirmation.secondaryAir() && !confirmation.primaryAir(), "server air confirms only matching target");
        confirmation.update("second", false);
        check(!confirmation.secondaryAir(), "server rebound revokes confirmation");
        confirmation.update("main", true);
        confirmation.track("new", "second");
        check(!confirmation.primaryAir(), "new target must not inherit confirmation");
        confirmation.update("unrelated", true);
        check(!confirmation.primaryAir() && !confirmation.secondaryAir(), "unrelated update must be ignored");
        confirmation.reset();
        check(!confirmation.primaryAir() && !confirmation.secondaryAir(), "reset must clear both confirmations");
        System.out.println("PacketMineRecoveryTest: PASS");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static final class ServerMining {
        String miningPos;
        String failedMiningPos;
        int stops;
        final List<String> broken = new ArrayList<>();
        void accept(String pos, PacketMineRecovery.Action action) {
            if (action == PacketMineRecovery.Action.START) miningPos = pos;
            else if (pos.equals(miningPos)) {
                if (stops++ == 0) failedMiningPos = pos;
                else broken.add(pos);
            }
        }
    }
}
