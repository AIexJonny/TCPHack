// F:/TCPHack/tools/tests/CrystalLifecycleRegression.java
import team.tcp.mod.modules.impl.combat.CrystalLifecycle;
public final class CrystalLifecycleRegression {
    static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    public static void main(String[] args) {
        CrystalLifecycle c = new CrystalLifecycle();
        long pos = 42, now = 100;
        c.placed(pos, now);
        check(c.occupied(pos, now), "pending placement blocks duplicates");
        c.spawned(1, pos, now + 1);
        check(c.own(1), "sent placement matched");
        check(!c.attacked(1, now + 1), "new generation immediately eligible");
        c.attackSent(1, now + 2);
        check(c.attacked(1, now + 3), "same entity deduplicated");
        check(!c.occupied(pos, now + 3), "optimistic replacement does not wait RTT");
        c.placed(pos, now + 3);
        check(c.occupied(pos, now + 3), "one replacement only");
        c.spawned(2, pos, now + 4);
        check(c.own(2) && !c.attacked(2, now + 4), "new id not throttled");
        c.attackSent(2, now + 4);
        check(!c.occupied(pos, now + 4), "old generation does not block new chain");
        c.spawned(2, pos, now + 5);
        check(c.attacked(2, now + 5), "duplicate spawn preserves attack state");
        check(!c.attacked(2, now + 254), "lost ack can retry at deadline");
        c.disappeared(2, now + 255);
        c.spawned(2, pos, now + 256);
        check(c.attacked(2, now + 256), "gone id not resurrected");
        c.clear();
        for(int i=0;i<1000;i++) { c.placed(i, 1000); c.spawned(i, i, 1000); }
        check(c.size() <= 512, "bounded state");
        c.expire(3000);
        check(c.size() == 0, "expired records removed");
        for(int id=0; id<100; id++) {
            long time=4000+id;
            c.placed(pos,time); c.spawned(id,pos,time);
            check(!c.attacked(id,time), "continuous fresh ids retain throughput");
            c.attackSent(id,time);
            check(!c.occupied(pos,time), "continuous optimistic chain");
        }
        System.out.println("CrystalLifecycleRegression PASS: optimistic chain, dedupe, retry, tombstone, bounded expiry");
    }
}
