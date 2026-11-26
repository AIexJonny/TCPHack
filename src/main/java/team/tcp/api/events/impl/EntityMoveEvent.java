// F:\TCPHack\src\main\java\team\tcp\api\events\impl\EntityMoveEvent.java
package team.tcp.api.events.impl;

import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;

/**
 * 坐骑移动事件 (Meteor 风格).
 * 由 MixinEntity.onMove 在 Entity.move(MovementType, Vec3d) 的 HEAD 处触发,
 * 任何 entity 调用 move() 都会触发,模块自行用 getControllingPassenger() 过滤.
 * 单例 + get() 复用,避免每 tick 频繁分配对象.
 */
public class EntityMoveEvent {
    private static final EntityMoveEvent INSTANCE = new EntityMoveEvent();

    private Entity entity;
    private Vec3d movement;

    private EntityMoveEvent() {
    }

    public static EntityMoveEvent get(Entity entity, Vec3d movement) {
        INSTANCE.entity = entity;
        INSTANCE.movement = movement;
        return INSTANCE;
    }

    public Entity getEntity() {
        return this.entity;
    }

    public Vec3d getMovement() {
        return this.movement;
    }
}
