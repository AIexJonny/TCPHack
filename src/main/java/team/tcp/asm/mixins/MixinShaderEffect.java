// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.api.interfaces.IShaderEffectHook;
import team.tcp.asm.accessors.IPostProcessShader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.PostEffectPass;
import net.minecraft.client.gl.PostEffectProcessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={PostEffectProcessor.class})
public class MixinShaderEffect
implements IShaderEffectHook {
    // [崩溃预防·2026-10-03] 同 MixinInGameHud：@Unique final + 初始化器不会被合并，字段恒为 null。
    @Unique
    private List<String> fakedBufferNames;
    @Shadow
    @Final
    private Map<String, Framebuffer> targetsByName;
    @Shadow
    @Final
    private List<PostEffectPass> passes;

    @Override
    public void tcpClient$addHook(String name, Framebuffer buffer) {
        Framebuffer previousFramebuffer = this.targetsByName.get(name);
        if (previousFramebuffer == buffer) {
            return;
        }
        if (previousFramebuffer != null) {
            for (PostEffectPass pass : this.passes) {
                if (pass.input == previousFramebuffer) {
                    ((IPostProcessShader)pass).setInput(buffer);
                }
                if (pass.output != previousFramebuffer) continue;
                ((IPostProcessShader)pass).setOutput(buffer);
            }
            this.targetsByName.remove(name);
            if (this.fakedBufferNames != null) {
                this.fakedBufferNames.remove(name);
            }
        }
        this.targetsByName.put(name, buffer);
        if (this.fakedBufferNames == null) {
            this.fakedBufferNames = new ArrayList<String>();
        }
        this.fakedBufferNames.add(name);
    }

    @Inject(method={"close"}, at={@At(value="HEAD")})
    void deleteFakeBuffersHook(CallbackInfo ci) {
        if (this.fakedBufferNames == null) {
            return;
        }
        for (String fakedBufferName : this.fakedBufferNames) {
            this.targetsByName.remove(fakedBufferName);
        }
    }
}
