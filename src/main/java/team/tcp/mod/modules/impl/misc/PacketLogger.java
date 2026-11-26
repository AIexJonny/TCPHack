// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.misc;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.EntityVelocityUpdateEvent;
import team.tcp.api.events.impl.PacketEvent;
import team.tcp.core.impl.CommandManager;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.combat.Criticals;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.asm.accessors.*;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.CommonPongC2SPacket;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PickFromInventoryC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.util.hit.BlockHitResult;

public class PacketLogger
extends Module {
    public static PacketLogger INSTANCE;
    // 逐帧移动日志（MoveFull / MovePosition / MoveLook / MoveGround / VehicleMove）已整体移除。
    // 原因：这些包每个游戏刻都会发送（约 20 次/秒），一旦开启就会把聊天栏刷爆，
    // 而且内容几乎完全相同、信息量为零。保留下来的都是离散事件类日志。
    private final BooleanSetting playerAction = this.add(new BooleanSetting("PlayerAction", false));
    private final BooleanSetting updateSlot = this.add(new BooleanSetting("UpdateSlot", false));
    private final BooleanSetting handSwing = this.add(new BooleanSetting("HandSwing", false));
    private final BooleanSetting pong = this.add(new BooleanSetting("Pong", false));
    private final BooleanSetting interactEntity = this.add(new BooleanSetting("InteractEntity", false));
    private final BooleanSetting interactBlock = this.add(new BooleanSetting("InteractBlock", false));
    private final BooleanSetting interactItem = this.add(new BooleanSetting("InteractItem", false));
    private final BooleanSetting closeScreen = this.add(new BooleanSetting("CloseScreen", false));
    private final BooleanSetting command = this.add(new BooleanSetting("ClientCommand", false));
    private final BooleanSetting status = this.add(new BooleanSetting("ClientStatus", false));
    private final BooleanSetting clickSlot = this.add(new BooleanSetting("ClickSlot", false));
    private final BooleanSetting pickInventory = this.add(new BooleanSetting("PickInventory", false));
    private final BooleanSetting teleportConfirm = this.add(new BooleanSetting("TeleportConfirm", false));
    private final BooleanSetting s2cVelocity = this.add(new BooleanSetting("S2cVelocity", false));

    public PacketLogger() {
        super("PacketLogger", Module.Category.Misc);
        this.setChinese("\u6570\u636e\u5305\u8bb0\u5f55");
        INSTANCE = this;
    }

    private void logPacket(String msg, Object ... args) {
        String s = String.format(msg, args);
        CommandManager.sendMessage(s);
    }

    @EventListener(priority=999999)
    public void velocity(EntityVelocityUpdateEvent event) {
        if (this.s2cVelocity.getValue() && event.getEntity() == PacketLogger.mc.player) {
            this.logPacket("S2C Velocity, x: %s, y: %s, z: %s, isExplosion: %s", event.getX(), event.getY(), event.getZ(), event.isExplosion());
        }
    }

    @EventListener(priority=-999999)
    public void onPacketSend(PacketEvent.Send event) {
        Packet<?> rawPacket = event.getPacket();
        if (rawPacket instanceof PlayerActionC2SPacket) {
            PlayerActionC2SPacket packet = (PlayerActionC2SPacket)rawPacket;
            // getPos/getDirection/getAction 在 1.21.1 本就是 public，无需 accessor 强转
            // （原先强转到未注册的 IPlayerActionC2SPacket 会抛 ClassCastException）
            if (this.playerAction.getValue() && packet.getDirection() != null) {
                this.logPacket("PlayerAction - action: %s, direction: %s, pos: %s", packet.getAction().name(), packet.getDirection().name(), packet.getPos().toShortString());
            }
        }
        if (rawPacket instanceof UpdateSelectedSlotC2SPacket) {
            UpdateSelectedSlotC2SPacket packet = (UpdateSelectedSlotC2SPacket)rawPacket;
            if (this.updateSlot.getValue()) {
                this.logPacket("UpdateSlot - slot: %d", ((IUpdateSelectedSlotC2SPacket)packet).getSelectedSlot());
            }
        }
        if (rawPacket instanceof HandSwingC2SPacket) {
            HandSwingC2SPacket packet = (HandSwingC2SPacket)rawPacket;
            if (this.handSwing.getValue()) {
                this.logPacket("HandSwing - hand: %s", ((IHandSwingC2SPacket)packet).getHand().name());
            }
        }
        if (rawPacket instanceof CommonPongC2SPacket) {
            CommonPongC2SPacket packet = (CommonPongC2SPacket)rawPacket;
            if (this.pong.getValue()) {
                this.logPacket("Pong - %d", packet.getParameter());
            }
        }
        if (rawPacket instanceof PlayerInteractEntityC2SPacket) {
            PlayerInteractEntityC2SPacket packet = (PlayerInteractEntityC2SPacket)rawPacket;
            if (this.interactEntity.getValue()) {
                this.logPacket("InteractEntity - Entity: %s, id: %s", Criticals.getEntity(packet).getName().getString(), Criticals.getEntity(packet).getId());
            }
        }
        if (rawPacket instanceof PlayerInteractBlockC2SPacket) {
            PlayerInteractBlockC2SPacket packet = (PlayerInteractBlockC2SPacket)rawPacket;
            IPlayerInteractBlockC2SPacket accessor = (IPlayerInteractBlockC2SPacket)packet;
            if (this.interactBlock.getValue()) {
                BlockHitResult blockHitResult = accessor.getBlockHitResult();
                this.logPacket("InteractBlock - pos: %s, dir: %s, hand: %s", blockHitResult.getBlockPos().toShortString(), blockHitResult.getSide().name(), accessor.getHand().name());
            }
        }
        if (rawPacket instanceof PlayerInteractItemC2SPacket) {
            PlayerInteractItemC2SPacket packet = (PlayerInteractItemC2SPacket)rawPacket;
            if (this.interactItem.getValue()) {
                this.logPacket("InteractItem - hand: %s", ((IPlayerInteractItemC2SPacket)packet).getHand().name());
            }
        }
        if (rawPacket instanceof CloseHandledScreenC2SPacket) {
            CloseHandledScreenC2SPacket packet = (CloseHandledScreenC2SPacket)rawPacket;
            if (this.closeScreen.getValue()) {
                this.logPacket("CloseScreen - id: %s", packet.getSyncId());
            }
        }
        if (rawPacket instanceof ClientCommandC2SPacket) {
            ClientCommandC2SPacket packet = (ClientCommandC2SPacket)rawPacket;
            if (this.command.getValue()) {
                this.logPacket("ClientCommand - mode: %s", packet.getMode().name());
            }
        }
        if (rawPacket instanceof ClientStatusC2SPacket) {
            ClientStatusC2SPacket packet = (ClientStatusC2SPacket)rawPacket;
            if (this.status.getValue()) {
                this.logPacket("ClientStatus - mode: %s", packet.getMode().name());
            }
        }
        if (rawPacket instanceof ClickSlotC2SPacket) {
            ClickSlotC2SPacket packet = (ClickSlotC2SPacket)rawPacket;
            if (this.clickSlot.getValue()) {
                this.logPacket("ClickSlot - type: %s, slot: %s, button: %s, id: %s", packet.getActionType().name(), packet.getSlot(), packet.getButton(), packet.getSyncId());
            }
        }
        if (rawPacket instanceof PickFromInventoryC2SPacket) {
            PickFromInventoryC2SPacket packet = (PickFromInventoryC2SPacket)rawPacket;
            if (this.pickInventory.getValue()) {
                this.logPacket("PickInventory - slot: %s", packet.getSlot());
            }
        }
        if (rawPacket instanceof TeleportConfirmC2SPacket) {
            TeleportConfirmC2SPacket packet = (TeleportConfirmC2SPacket)rawPacket;
            if (this.teleportConfirm.getValue()) {
                this.logPacket("TeleportConfirm - id: %s", packet.getTeleportId());
            }
        }
    }
}

