// 反编译来源：CFR 0.152
package team.tcp.asm.accessors;

import java.util.List;
import net.minecraft.client.gl.PostEffectPass;
import net.minecraft.client.gl.PostEffectProcessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value={PostEffectProcessor.class})
public interface IPostEffectProcessor {
    @Accessor
    public List<PostEffectPass> getPasses();
}

