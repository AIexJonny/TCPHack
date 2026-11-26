// F:/TCPHack/tools/tests/predict/src/net/minecraft/util/math/BlockPos.java
// 独立测试替身，仅供真实 PredictUtil 算法回归。
package net.minecraft.util.math; public class BlockPos { public final int x,y,z; public BlockPos(double x,double y,double z){this.x=(int)Math.floor(x);this.y=(int)Math.floor(y);this.z=(int)Math.floor(z);} }
