// F:/TCPHack/tools/tests/predict/src/net/minecraft/util/math/Box.java
// 独立测试替身，仅供真实 PredictUtil 算法回归。
package net.minecraft.util.math; public class Box { public final double minX,minY,minZ,maxX,maxY,maxZ; public Box(double a,double b,double c,double d,double e,double f){minX=a;minY=b;minZ=c;maxX=d;maxY=e;maxZ=f;} public Box(BlockPos p){this(p.x,p.y,p.z,p.x+1,p.y+1,p.z+1);} public boolean intersects(Box b){return minX<b.maxX&&maxX>b.minX&&minY<b.maxY&&maxY>b.minY&&minZ<b.maxZ&&maxZ>b.minZ;} }
