// F:/TCPHack/tools/tests/breaker/stubs/net/minecraft/util/math/Vec3d.java
package net.minecraft.util.math; public record Vec3d(double x,double y,double z){public double squaredDistanceTo(Vec3d p){return (x-p.x)*(x-p.x)+(y-p.y)*(y-p.y)+(z-p.z)*(z-p.z);} public double distanceTo(Vec3d p){return Math.sqrt(squaredDistanceTo(p));}}
