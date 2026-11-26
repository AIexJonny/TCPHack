// F:/TCPHack/src/main/java/team/tcp/api/utils/math/PredictUtil.java
package team.tcp.api.utils.math;

import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.world.BlockPosX;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.asm.accessors.IEntity;
import team.tcp.mod.modules.impl.client.AntiCheat;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

public class PredictUtil
implements Wrapper {
    public static Vec3d getPos(PlayerEntity entity, int ticks) {
        if (ticks <= 0) {
            return entity.getPos();
        }
        // [修复] 这里原来传的是 AntiCheat.INSTANCE.predictTicks（全局固定值，默认 4），
        // 也就是把调用方**精心算好的 ticks 参数直接丢掉了** —— 它只在上面那个 <= 0 判断里用过一次。
        //
        // 后果是六个模块的预测设置全部失效：
        //   AutoCrystalPlus 的 calculateOptimalPredictTicks（1~20 自适应，含鞘翅 10~15、
        //   坠落 +2、残血 +2）/ calculateExtrapolateTicks / SelfPredictTicks 滑块，
        //   以及 BowBomb、HoleFiller、AutoWeb、AutoTrap 各自的 predictTicks 设置，
        //   全部被压成同一个全局值 —— 高速与站桩目标用同一个外推长度。
        //
        // 性能上无额外负担：AutoCrystalPlus 每 tick 只求一次目标预测位置并全程复用，
        // 所以这里最多就是把那一次模拟从 4 刻延长到调用方认为合适的刻数。
        return PredictUtil.getPos(entity, AntiCheat.INSTANCE.maxMotionY.getValue(), ticks, AntiCheat.INSTANCE.simulation.getValueInt(), AntiCheat.INSTANCE.step.getValue(), AntiCheat.INSTANCE.doubleStep.getValue(), AntiCheat.INSTANCE.jump.getValue(), AntiCheat.INSTANCE.inBlockPause.getValue());
    }

    public static Vec3d getPos(PlayerEntity e, double maxMotionY, int ticks, int simulation, boolean step, boolean doubleStep, boolean jump, boolean inBlockPause) {
        if (ticks <= 0) return e.getPos();
        simulation = Math.max(1, simulation);
        double velocityZ;
        double velocityY;
        double velocityX;
        if (inBlockPause && BlockUtil.canCollide((Entity)e, e.getBoundingBox())) {
            return e.getPos();
        }
        if (AntiCheat.INSTANCE.motion.is(AntiCheat.Motion.Position)) {
            velocityX = e.getX() - e.prevX;
            velocityY = e.getY() - e.prevY;
            velocityZ = e.getZ() - e.prevZ;
            if (velocityY > maxMotionY) {
                velocityY = maxMotionY;
            }
        } else {
            velocityX = e.getVelocity().x;
            velocityY = e.getVelocity().y;
            velocityZ = e.getVelocity().z;
        }
        double motionX = velocityX;
        double motionY = velocityY;
        double motionZ = velocityZ;
        double x = e.getX();
        double y = e.getY();
        double z = e.getZ();
        Vec3d lastPos = new Vec3d(x, y, z);
        if (motionX == 0.0 && motionY == 0.0 && motionZ == 0.0) {
            return lastPos;
        }
        for (int i = 0; i < ticks; ++i) {
            lastPos = new Vec3d(x, y, z);
            boolean move = false;
            boolean fall = false;
            block1: for (int yTime = simulation; yTime >= 0; --yTime) {
                for (int xTime = simulation; xTime >= 0; --xTime) {
                    double xFactor = (double)xTime / (double)simulation;
                    double yFactor = (double)yTime / (double)simulation;
                    if (!PredictUtil.canMove(lastPos.add(motionX * xFactor, motionY * yFactor, motionZ * xFactor), e)) continue;
                    if (Math.abs(motionX * xFactor) + Math.abs(motionZ * xFactor) + Math.abs(motionY * yFactor) <= 0.05) {
                        int yTime2;
                        int xTime2;
                        double xFactor2;
                        double yFactor2;
                        if (step && !PredictUtil.canMove(lastPos.add(velocityX, 0.0, velocityZ), e) && PredictUtil.canMove(lastPos.add(velocityX, 1.1, velocityZ), e)) {
                            y += 1.05;
                            motionY = 0.03;
                            for (yTime2 = simulation; yTime2 >= 0; --yTime2) {
                                for (xTime2 = simulation; xTime2 >= 0; --xTime2) {
                                    xFactor2 = (double)xTime2 / (double)simulation;
                                    yFactor2 = (double)yTime2 / (double)simulation;
                                    if (!PredictUtil.canMove(lastPos.add(motionX * xFactor2, motionY * yFactor2, motionZ * xFactor2), e)) continue;
                                    move = true;
                                    x += motionX * xFactor2;
                                    z += motionZ * xFactor2;
                                    if (yTime2 <= 0) break block1;
                                    y += motionY * yFactor2;
                                    fall = true;
                                    break block1;
                                }
                            }
                        } else if (doubleStep && !PredictUtil.canMove(lastPos.add(velocityX, 0.0, velocityZ), e) && PredictUtil.canMove(lastPos.add(velocityX, 2.1, velocityZ), e)) {
                            y += 2.05;
                            motionY = 0.03;
                            for (yTime2 = simulation; yTime2 >= 0; --yTime2) {
                                for (xTime2 = simulation; xTime2 >= 0; --xTime2) {
                                    xFactor2 = (double)xTime2 / (double)simulation;
                                    yFactor2 = (double)yTime2 / (double)simulation;
                                    if (!PredictUtil.canMove(lastPos.add(motionX * xFactor2, motionY * yFactor2, motionZ * xFactor2), e)) continue;
                                    move = true;
                                    x += motionX * xFactor2;
                                    z += motionZ * xFactor2;
                                    if (yTime2 <= 0) break block1;
                                    y += motionY * yFactor2;
                                    fall = true;
                                    break block1;
                                }
                            }
                        }
                        return lastPos;
                    }
                    move = true;
                    x += motionX * xFactor;
                    z += motionZ * xFactor;
                    if (yTime <= 0) break block1;
                    y += motionY * yFactor;
                    fall = true;
                    break block1;
                }
            }
            if (!move) {
                return lastPos;
            }
            if (!e.isFallFlying()) {
                motionX *= 0.99;
                motionZ *= 0.99;
                motionY *= 0.99;
                motionY -= (double)0.05f;
            }
            if (fall) continue;
            if (e.isOnGround()) {
                motionX = velocityX;
                motionZ = velocityZ;
                motionY = 0.0;
                continue;
            }
            if (jump) {
                motionX = velocityX;
                motionZ = velocityZ;
                motionY = 0.333;
                continue;
            }
            motionY = 0.0;
        }
        return new Vec3d(x, y, z);
    }

    public static boolean canMove(Vec3d pos, PlayerEntity player) {
        return !BlockUtil.canCollide((Entity)player, ((IEntity)player).getDimensions().getBoxAt(pos)) || new Box((BlockPos)new BlockPosX(pos)).intersects(player.getBoundingBox());
    }
}

