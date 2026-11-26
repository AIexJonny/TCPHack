// F:/TCPHack/tools/tests/predict/src/team/tcp/api/utils/world/BlockUtil.java
// 独立测试替身，仅供真实 PredictUtil 算法回归。
package team.tcp.api.utils.world; import java.util.function.Predicate; import net.minecraft.entity.Entity; import net.minecraft.util.math.Box; public class BlockUtil { public static Predicate<Box> collision=b->false; public static int calls; public static boolean canCollide(Entity e,Box b){calls++; if(!Double.isFinite(b.minX)||!Double.isFinite(b.minY)||!Double.isFinite(b.minZ)) throw new AssertionError("Nonfinite collision box"); return collision.test(b);} }
