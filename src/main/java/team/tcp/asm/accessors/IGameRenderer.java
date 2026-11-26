// 反编译来源：CFR 0.152
package team.tcp.asm.accessors;

import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value={GameRenderer.class})
public interface IGameRenderer {
    @Invoker(value="renderHand")
    public void IRenderHand(Camera var1, float var2, Matrix4f var3);
}

