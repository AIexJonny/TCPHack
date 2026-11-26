// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import net.minecraft.entity.player.PlayerEntity;

public class TotemEvent {
    private static final TotemEvent INSTANCE = new TotemEvent();
    private PlayerEntity player;

    private TotemEvent() {
    }

    public static TotemEvent get(PlayerEntity player) {
        TotemEvent.INSTANCE.player = player;
        return INSTANCE;
    }

    public PlayerEntity getPlayer() {
        return this.player;
    }
}

