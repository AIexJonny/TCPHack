// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import team.tcp.api.interfaces.IChatHudLineHook;
import team.tcp.api.utils.math.FadeUtils;
import net.minecraft.client.gui.hud.ChatHudLine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value={ChatHudLine.Visible.class})
public class MixinChatHudLineVisible
implements IChatHudLineHook {
    @Unique
    private int id = 0;
    @Unique
    private boolean sync = false;
    @Unique
    private FadeUtils fade;

    @Override
    public int tcpClient$getMessageId() {
        return this.id;
    }

    @Override
    public void tcpClient$setMessageId(int id) {
        this.id = id;
    }

    @Override
    public boolean tcpClient$getSync() {
        return this.sync;
    }

    @Override
    public void tcpClient$setSync(boolean sync) {
        this.sync = sync;
    }

    @Override
    public FadeUtils tcpClient$getFade() {
        return this.fade;
    }

    @Override
    public void tcpClient$setFade(FadeUtils fade) {
        this.fade = fade;
    }
}

