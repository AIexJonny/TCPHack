// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import team.tcp.api.events.Event;
import net.minecraft.entity.projectile.FireworkRocketEntity;

public class RemoveFireworkEvent
extends Event {
    public static final RemoveFireworkEvent instance = new RemoveFireworkEvent();
    private FireworkRocketEntity entity;

    private RemoveFireworkEvent() {
    }

    public static RemoveFireworkEvent get(FireworkRocketEntity entity) {
        RemoveFireworkEvent.instance.entity = entity;
        instance.setCancelled(false);
        return instance;
    }

    public FireworkRocketEntity getRocketEntity() {
        return this.entity;
    }
}

