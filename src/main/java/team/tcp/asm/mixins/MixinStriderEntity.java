// F:\TCPHack\src\main\java\team\tcp\asm\mixins\MixinStriderEntity.java
package team.tcp.asm.mixins;

import team.tcp.mod.modules.impl.movement.EntityControl;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.StriderEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 炽足兽 Mixin: 强制 saddled,让玩家无鞍也能骑乘 + 控制加速.
 * 与 MixinPigEntity 采用同样的模式,仅在 spoofSaddle 开启时介入.
 */
@Mixin(value={StriderEntity.class})
public abstract class MixinStriderEntity
extends AnimalEntity {
    protected MixinStriderEntity(EntityType<? extends AnimalEntity> entityType, World world) {
        super(entityType, world);
    }

    @Inject(method={"isSaddled"}, at={@At(value="HEAD")}, cancellable=true)
    public void onIsSaddled(CallbackInfoReturnable<Boolean> cir) {
        // null 守卫: mixin 加载可能早于主类初始化
        if (EntityControl.INSTANCE != null && EntityControl.INSTANCE.isOn() && EntityControl.INSTANCE.spoofSaddle.getValue()) {
            cir.setReturnValue(true);
        }
    }
}
