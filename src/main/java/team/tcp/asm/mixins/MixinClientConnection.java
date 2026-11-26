// F:/TCPHack/src/main/java/team/tcp/asm/mixins/MixinClientConnection.java
package team.tcp.asm.mixins;

import team.tcp.tcp;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.utils.TranslationDict;
import team.tcp.core.impl.CommandManager;
import team.tcp.mod.modules.impl.client.ClientSetting;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.timeout.TimeoutException;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.handler.PacketEncoderException;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.packet.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={ClientConnection.class})
public class MixinClientConnection {
    @Inject(at={@At(value="HEAD")}, method={"handlePacket"}, cancellable=true)
    private static <T extends PacketListener> void onHandlePacket(Packet<T> packet, PacketListener listener, CallbackInfo ci) {
        PacketEvent.Receive event = new PacketEvent.Receive(packet);
        tcp.EVENT_BUS.post(event);
        if (event.isCancelled()) {
            ci.cancel();
        }
    }

    @Inject(method={"send(Lnet/minecraft/network/packet/Packet;)V"}, at={@At(value="HEAD")}, cancellable=true)
    private void onSendPacketPre(Packet<?> packet, CallbackInfo info) {
        PacketEvent.Send event = new PacketEvent.Send(packet);
        tcp.EVENT_BUS.post(event);
        if (event.isCancelled()) {
            info.cancel();
        }
    }

    // 仅在实际委托发送后通知；HEAD 取消不会经过此注入点。Sent 仍不代表服务端确认。
    @Inject(method={"send(Lnet/minecraft/network/packet/Packet;)V"}, at=@At(value="INVOKE", target="Lnet/minecraft/network/ClientConnection;send(Lnet/minecraft/network/packet/Packet;Lnet/minecraft/network/PacketCallbacks;)V", shift=At.Shift.AFTER), require=1)
    private void onSendPacketPost(Packet<?> packet, CallbackInfo info) {
        PacketEvent.Sent event = new PacketEvent.Sent(packet);
        tcp.EVENT_BUS.post(event);
    }

    @Inject(method={"exceptionCaught"}, at={@At(value="HEAD")}, cancellable=true)
    private void exceptionCaught(ChannelHandlerContext context, Throwable throwable, CallbackInfo ci) {
        if (!(throwable instanceof TimeoutException) && !(throwable instanceof PacketEncoderException) && ClientSetting.INSTANCE.caughtException.getValue()) {
            if (ClientSetting.INSTANCE.log.getValue()) {
                CommandManager.sendMessage(TranslationDict.tr("\u00a74Caught exception \u00a77", "\u00a74\u6355\u83b7\u5f02\u5e38 \u00a77") + throwable.getMessage());
            }
            ci.cancel();
        }
    }
}
