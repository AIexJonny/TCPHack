// 反编译来源：CFR 0.152
package team.tcp.asm.accessors;

import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value={ExplosionS2CPacket.class})
public interface IExplosionS2CPacket {
    @Mutable
    @Accessor(value="playerVelocityX")
    public void setVelocityX(float var1);

    @Mutable
    @Accessor(value="playerVelocityY")
    public void setVelocityY(float var1);

    @Mutable
    @Accessor(value="playerVelocityZ")
    public void setVelocityZ(float var1);

    @Accessor(value="playerVelocityX")
    public float getX();

    @Accessor(value="playerVelocityY")
    public float getY();

    @Accessor(value="playerVelocityZ")
    public float getZ();
}

