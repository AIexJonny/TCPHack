// 反编译来源：CFR 0.152
package team.tcp.api.interfaces;

import net.minecraft.text.Text;

public interface IChatHudHook {
    public void tcpClient$addMessage(Text var1, int var2);

    public void tcpClient$addMessage(Text var1);

    public void tcpClient$addMessageOutSync(Text var1, int var2);
}
