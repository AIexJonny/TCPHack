// F:/TCPHack/tools/tests/MiningFootprintRegression.java
import team.tcp.api.utils.combat.MiningFootprint;
import team.tcp.api.utils.combat.MiningFootprint.Cell;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicInteger;

public class MiningFootprintRegression {
    static int tests;
    static Cell c(int x, int z) { return new Cell(x, z); }
    static void check(boolean ok, String label) { tests++; if (!ok) throw new AssertionError(label); }
    static void enclosed(Set<Cell> inside, int boundary) {
        for (Cell seed : inside) {
            var shape = MiningFootprint.discover(Set.of(seed), inside::contains, p -> !inside.contains(p));
            check(shape.enclosed() && shape.interior().equals(inside), "complete shape " + inside);
            check(shape.boundary().size() == boundary, "boundary " + inside);
            check(shape.boundary().stream().noneMatch(inside::contains), "no internal walls");
        }
    }
    public static void main(String[] args) {
        enclosed(Set.of(c(0, 0)), 4);
        enclosed(Set.of(c(0, 0), c(1, 0)), 6);
        enclosed(Set.of(c(0, 0), c(1, 0), c(2, 0)), 8);
        enclosed(Set.of(c(0, 0), c(1, 0), c(0, 1)), 7);
        enclosed(Set.of(c(0, 0), c(1, 0), c(0, 1), c(1, 1)), 8);
        enclosed(Set.of(c(-2, -3), c(-1, -3), c(-2, -2)), 7);
        AtomicInteger reads = new AtomicInteger();
        var open = MiningFootprint.discover(Set.of(c(0, 0)), p -> { reads.incrementAndGet(); return true; }, p -> false);
        check(!open.enclosed() && open.interior().size() == 1, "open terrain fallback");
        check(reads.get() <= 16, "bounded exploration");
        Set<Cell> line5 = Set.of(c(0,0),c(1,0),c(2,0),c(3,0),c(4,0));
        check(!MiningFootprint.discover(Set.of(c(0,0)), line5::contains, p -> !line5.contains(p)).enclosed(), "five-cell rejects truncation");
        var burrow = MiningFootprint.discover(Set.of(c(0,0)), p -> false, p -> true);
        check(burrow.boundary().size() == 4 && burrow.interior().contains(c(0,0)), "solid occupied remains seed");
        var straddle = MiningFootprint.discover(Set.of(c(0,0),c(1,0),c(0,1),c(1,1)), p -> false, p -> true);
        check(straddle.boundary().size() == 8, "four-cell straddle excludes internal blocks");
        var unsupported = MiningFootprint.discover(Set.of(c(0,0)), p -> false, p -> false);
        check(!unsupported.enclosed(), "no floor/wall is not hole");
        System.out.println("PASS MiningFootprint tests=" + tests + " openReads=" + reads.get());
    }
}
