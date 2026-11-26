// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import team.tcp.api.events.Event;
import net.minecraft.entity.Entity;

public class TickEntityEvent
extends Event {
    private static final TickEntityEvent INSTANCE = new TickEntityEvent();
    private Entity entity;

    private TickEntityEvent() {
    }

    public static TickEntityEvent get(Entity entity) {
        TickEntityEvent.INSTANCE.entity = entity;
        INSTANCE.setCancelled(false);
        return INSTANCE;
    }

    public Entity getEntity() {
        return this.entity;
    }
}

