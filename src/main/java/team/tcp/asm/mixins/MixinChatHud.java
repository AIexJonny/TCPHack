// 反编译来源：CFR 0.152
package team.tcp.asm.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import team.tcp.api.interfaces.IChatHudHook;
import team.tcp.api.interfaces.IChatHudLineHook;
import team.tcp.api.utils.math.FadeUtils;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.asm.accessors.IChatHud;
import team.tcp.mod.modules.impl.client.ChatOptimize;
import team.tcp.mod.modules.impl.client.ClientSetting;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
import net.minecraft.client.gui.hud.MessageIndicator;
import net.minecraft.network.message.MessageSignatureData;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={ChatHud.class})
public abstract class MixinChatHud
implements IChatHudHook {
    @Unique
    private int nextMessageId = 0;
    @Unique
    private boolean nextSync;
    @Unique
    private int chatLineIndex;
    @Final
    @Shadow
    private List<ChatHudLine.Visible> visibleMessages;
    @Shadow
    @Final
    private List<ChatHudLine> messages;

    @Inject(method={"<init>"}, at={@At(value="TAIL")})
    public void onInit(MinecraftClient client, CallbackInfo ci) {
        ((IChatHud)((Object)this)).setMessages(new CopyOnWriteArrayList<ChatHudLine>());
        ((IChatHud)((Object)this)).setVisibleMessages(new CopyOnWriteArrayList<ChatHudLine.Visible>());
    }

    @Override
    public void tcpClient$addMessage(Text message, int id) {
        this.nextMessageId = id;
        this.nextSync = true;
        this.addMessage(message);
        this.nextSync = false;
        this.nextMessageId = 0;
    }

    @Override
    public void tcpClient$addMessage(Text message) {
        this.nextSync = true;
        this.addMessage(message);
        this.nextSync = false;
    }

    @Override
    public void tcpClient$addMessageOutSync(Text message, int id) {
        this.nextMessageId = id;
        this.addMessage(message);
        this.nextMessageId = 0;
    }

    @Inject(method={"addVisibleMessage"}, at={@At(value="INVOKE", target="Ljava/util/List;add(ILjava/lang/Object;)V", ordinal=0, shift=At.Shift.AFTER)})
    private void onAddMessageAfterNewChatHudLineVisible(ChatHudLine message, CallbackInfo ci) {
        IChatHudLineHook line = (IChatHudLineHook)(Object)this.visibleMessages.getFirst();
        if (line != null) {
            line.tcpClient$setMessageId(this.nextMessageId);
            line.tcpClient$setSync(this.nextSync);
            line.tcpClient$setFade(new FadeUtils(ClientSetting.INSTANCE.animationTime.getValueInt()));
        }
    }

    @Inject(method={"addMessage(Lnet/minecraft/client/gui/hud/ChatHudLine;)V"}, at={@At(value="INVOKE", target="Ljava/util/List;add(ILjava/lang/Object;)V", ordinal=0, shift=At.Shift.AFTER)})
    private void onAddMessageAfterNewChatHudLine(ChatHudLine message, CallbackInfo ci) {
        IChatHudLineHook line = (IChatHudLineHook)(Object)this.messages.getFirst();
        if (line != null) {
            line.tcpClient$setMessageId(this.nextMessageId);
            line.tcpClient$setSync(this.nextSync);
            line.tcpClient$setFade(new FadeUtils(ClientSetting.INSTANCE.animationTime.getValueInt()));
        }
    }

    /**
     * 聊天优化：改写颜色。
     *
     * <p>用 {@code @ModifyVariable} 而不是重建整条消息，是为了让后面的 {@code onAddMessage}
     *（靠 nextMessageId 去重的逻辑）看到的仍是同一条消息 —— 只换样式、不换语义。
     */
    @ModifyVariable(method={"addMessage(Lnet/minecraft/text/Text;Lnet/minecraft/network/message/MessageSignatureData;Lnet/minecraft/client/gui/hud/MessageIndicator;)V"}, at=@At(value="HEAD"), index=1, argsOnly=true, require=0)
    private Text tcp$chatOptimize(Text message) {
        return ChatOptimize.rewrite(message);
    }

    /**
     * 保险丝：部分服务端 / 插件走的是单参重载 {@code addMessage(Text)}。
     * 上面那条只挂在三参重载上，这里再挂一遍，两条路都改写得到。
     *
     * <p>重复改写是安全的：改写后前缀与分隔符原样保留，第二次解析得到的结构与第一次相同。
     */
    @ModifyVariable(method={"addMessage(Lnet/minecraft/text/Text;)V"}, at=@At(value="HEAD"), index=1, argsOnly=true, require=0)
    private Text tcp$chatOptimizeShort(Text message) {
        return ChatOptimize.rewrite(message);
    }

    /** 聊天优化：广告屏蔽 / 一键全屏蔽 —— 直接不进聊天栏 */
    @Inject(at={@At(value="HEAD")}, method={"addMessage(Lnet/minecraft/text/Text;Lnet/minecraft/network/message/MessageSignatureData;Lnet/minecraft/client/gui/hud/MessageIndicator;)V"}, cancellable=true, require=0)
    private void tcp$chatFilter(Text message, MessageSignatureData signatureData, MessageIndicator indicator, CallbackInfo ci) {
        if (ChatOptimize.shouldBlock(message)) {
            ci.cancel();
        }
    }

    @Inject(at={@At(value="HEAD")}, method={"addMessage(Lnet/minecraft/text/Text;Lnet/minecraft/network/message/MessageSignatureData;Lnet/minecraft/client/gui/hud/MessageIndicator;)V"})
    private void onAddMessage(Text message, MessageSignatureData signatureData, MessageIndicator indicator, CallbackInfo ci) {
        if (this.nextMessageId != 0) {
            this.visibleMessages.removeIf(msg -> ((IChatHudLineHook)(Object)msg).tcpClient$getMessageId() == this.nextMessageId);
            this.messages.removeIf(msg -> ((IChatHudLineHook)(Object)msg).tcpClient$getMessageId() == this.nextMessageId);
        }
    }

    @Redirect(method={"addVisibleMessage"}, at=@At(value="INVOKE", target="Ljava/util/List;size()I", ordinal=2, remap=false), require=0)
    public int chatLinesSize(List<ChatHudLine.Visible> list) {
        return ClientSetting.INSTANCE.isOn() && ClientSetting.INSTANCE.infiniteChat.getValue() ? -2147483647 : list.size();
    }

    @Redirect(method={"render"}, at=@At(value="INVOKE", target="Lnet/minecraft/client/gui/DrawContext;drawTextWithShadow(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/OrderedText;III)I"), require=0)
    private int drawStringWithShadow(DrawContext drawContext, TextRenderer textRenderer, OrderedText text, int x, int y, int color) {
        IChatHudLineHook line = (IChatHudLineHook)(Object)this.visibleMessages.get(this.chatLineIndex);
        if (line != null) {
            FadeUtils fadeUtils = line.tcpClient$getFade();
            double ease = fadeUtils == null ? 0.0 : fadeUtils.ease(ClientSetting.INSTANCE.ease.getValue());
            double fade = 1.0 - ease;
            x += (int)(fade * ClientSetting.INSTANCE.animateOffset.getValue());
            double c = Math.max(10.0, (double)(color >> 24 & 0xFF) * ease);
            if (line.tcpClient$getSync()) {
                return drawContext.drawTextWithShadow(textRenderer, text, x, y, ColorUtil.injectAlpha(ClientSetting.INSTANCE.color.getValue(), ClientSetting.INSTANCE.fade.getValue() ? (int)c : color >> 24 & 0xFF).getRGB());
            }
            return drawContext.drawTextWithShadow(textRenderer, text, x, y, ColorUtil.injectAlpha(color, ClientSetting.INSTANCE.fade.getValue() ? (int)c : color >> 24 & 0xFF));
        }
        return drawContext.drawTextWithShadow(textRenderer, text, x, y, color);
    }

    @Inject(method={"render"}, at={@At(value="INVOKE", target="Lnet/minecraft/client/gui/hud/ChatHudLine$Visible;addedTime()I")})
    public void getChatLineIndex(CallbackInfo ci, @Local(ordinal=13) int chatLineIndex) {
        this.chatLineIndex = chatLineIndex;
    }

    @ModifyVariable(method={"render"}, at=@At(value="STORE"))
    private MessageIndicator removeMessageIndicator(MessageIndicator messageIndicator) {
        if (ClientSetting.INSTANCE.hideIndicator.getValue()) {
            return null;
        }
        return messageIndicator;
    }

    @Shadow
    public abstract void addMessage(Text var1);

    @Shadow
    public int getWidth() {
        return 0;
    }
}

