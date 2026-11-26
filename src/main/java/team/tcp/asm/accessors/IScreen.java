// 反编译来源：CFR 0.152
package team.tcp.asm.accessors;

import java.util.List;
import net.minecraft.client.gui.Drawable;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value={Screen.class})
public interface IScreen {
    @Accessor(value="drawables")
    public List<Drawable> getDrawables();
}

