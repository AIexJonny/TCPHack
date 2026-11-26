// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.mod.modules.impl.exploit.AntiPacket;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.network.PacketByteBuf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value={PacketByteBuf.class})
public abstract class MixinPacketByteBuf {
    @ModifyArg(method={"readNbt(Lio/netty/buffer/ByteBuf;)Lnet/minecraft/nbt/NbtCompound;"}, at=@At(value="INVOKE", target="Lnet/minecraft/network/PacketByteBuf;readNbt(Lio/netty/buffer/ByteBuf;Lnet/minecraft/nbt/NbtSizeTracker;)Lnet/minecraft/nbt/NbtElement;"))
    private static NbtSizeTracker xlPackets(NbtSizeTracker sizeTracker) {
        return AntiPacket.INSTANCE.isOn() && AntiPacket.INSTANCE.decode.getValue() ? NbtSizeTracker.ofUnlimitedBytes() : sizeTracker;
    }
}

