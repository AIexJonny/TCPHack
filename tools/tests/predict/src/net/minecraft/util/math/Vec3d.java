// F:/TCPHack/tools/tests/predict/src/net/minecraft/util/math/Vec3d.java
// 独立测试替身，仅供真实 PredictUtil 算法回归。
package net.minecraft.util.math; public class Vec3d { public final double x,y,z; public Vec3d(double x,double y,double z){this.x=x;this.y=y;this.z=z;} public Vec3d add(double a,double b,double c){return new Vec3d(x+a,y+b,z+c);} public String toString(){return x+","+y+","+z;} }
