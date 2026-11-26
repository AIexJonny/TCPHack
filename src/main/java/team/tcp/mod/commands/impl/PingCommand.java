// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.tcp;
import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.api.utils.TranslationDict;
import team.tcp.mod.commands.Command;
import java.util.List;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;

public class PingCommand
extends Command {
    private long sendTime;

    public PingCommand() {
        super("ping", "");
    }

    @Override
    public void runCommand(String[] parameters) {
        this.sendTime = System.currentTimeMillis();
        mc.getNetworkHandler().sendChatCommand("chat ");
        tcp.EVENT_BUS.subscribe(this);
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        return null;
    }

    @EventListener
    public void onPacketReceive(PacketEvent.Receive e) {
        GameMessageS2CPacket packet;
        Packet<?> packet2 = e.getPacket();
        if (packet2 instanceof GameMessageS2CPacket && ((packet = (GameMessageS2CPacket)packet2).content().getString().contains("chat.use") || packet.content().getString().contains("\u547d\u4ee4") || packet.content().getString().contains("Bad command") || packet.content().getString().contains("No such command") || packet.content().getString().contains("<--[HERE]") || packet.content().getString().contains("Unknown") || packet.content().getString().contains("\u5e2e\u52a9") || packet.content().getString().contains("\u6267\u884c\u9519\u8bef"))) {
            this.sendChatMessage(TranslationDict.tr("ping: ", "\u5ef6\u8fdf: ") + (System.currentTimeMillis() - this.sendTime) + "ms");
            tcp.EVENT_BUS.unsubscribe(this);
        }
    }
}
