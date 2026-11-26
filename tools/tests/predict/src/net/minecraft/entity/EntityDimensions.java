// F:/TCPHack/tools/tests/predict/src/net/minecraft/entity/EntityDimensions.java
// 独立测试替身，仅供真实 PredictUtil 算法回归。
package net.minecraft.entity; import net.minecraft.util.math.*; public class EntityDimensions { public Box getBoxAt(Vec3d p){return new Box(p.x-.3,p.y,p.z-.3,p.x+.3,p.y+1.8,p.z+.3);} }
