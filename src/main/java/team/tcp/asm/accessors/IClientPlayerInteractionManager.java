// 反编译来源：CFR 0.152
package team.tcp.asm.accessors;

import net.minecraft.client.network.ClientPlayerInteractionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value={ClientPlayerInteractionManager.class})
public interface IClientPlayerInteractionManager {
    @Accessor(value="lastSelectedSlot")
    public int getLastSelectedSlot();

    @Accessor(value="lastSelectedSlot")
    public void setLastSelectedSlot(int var1);
}

