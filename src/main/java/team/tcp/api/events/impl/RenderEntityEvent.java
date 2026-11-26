// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import team.tcp.api.events.Event;
import net.minecraft.entity.Entity;

public class RenderEntityEvent
extends Event {
    private static final RenderEntityEvent INSTANCE = new RenderEntityEvent();
    private Entity entity;

    private RenderEntityEvent() {
    }

    public static RenderEntityEvent get(Entity entity) {
        RenderEntityEvent.INSTANCE.entity = entity;
        INSTANCE.setCancelled(false);
        return INSTANCE;
    }

    public Entity getEntity() {
        return this.entity;
    }
}

