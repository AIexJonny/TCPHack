// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.misc;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.SendMessageEvent;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.StringSetting;

public class ChatAppend
extends Module {
    public static ChatAppend INSTANCE;
    /**
     * 置为 true 时跳过下一条外发消息的后缀追加，用后自动复位。
     * 迁移自 Alien 的同名机制：Punctuation（标点）发送的是 AES+Base64 密文，
     * 一旦被追加后缀（默认 " tcp"）对方 Base64 解码必然失败，标点会静默失效。
     * 线程前提：置位 → 发送 → 复位 全在同一条线程内同步完成（目前唯一调用方 Punctuation
     * 在 UpdateEvent 主线程执行），因此无需 volatile。
     */
    public static boolean ignoreNextMessage = false;
    private final StringSetting message = this.add(new StringSetting("Text", "tcp"));

    public ChatAppend() {
        super("ChatAppend", Module.Category.Misc);
        this.setChinese("\u6d88\u606f\u540e\u7f00");
        INSTANCE = this;
    }

    @EventListener
    public void onSendMessage(SendMessageEvent event) {
        // [迁移改动] 标点密文必须原样发出，不能被追加后缀
        if (ignoreNextMessage) {
            ignoreNextMessage = false;
            return;
        }
        if (ChatAppend.nullCheck() || event.isCancelled() || AutoReconnect.inQueueServer) {
            return;
        }
        Object message = event.message;
        if (((String)message).startsWith("/") || ((String)message).startsWith("!") || ((String)message).startsWith("$") || ((String)message).startsWith("#") || ((String)message).endsWith(this.message.getValue())) {
            return;
        }
        String suffix = this.message.getValue();
        event.message = (String)message + " " + suffix;
    }
}
