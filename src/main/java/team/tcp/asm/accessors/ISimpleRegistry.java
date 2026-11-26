// 反编译来源：CFR 0.152
package team.tcp.asm.accessors;

import java.util.Map;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value={SimpleRegistry.class})
public interface ISimpleRegistry<T> {
    @Accessor(value="valueToEntry")
    public Map<T, RegistryEntry.Reference<T>> getValueToEntry();
}

