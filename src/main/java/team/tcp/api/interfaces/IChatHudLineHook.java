// 反编译来源：CFR 0.152
package team.tcp.api.interfaces;

import team.tcp.api.utils.math.FadeUtils;

public interface IChatHudLineHook {
    public int tcpClient$getMessageId();

    public void tcpClient$setMessageId(int var1);

    public boolean tcpClient$getSync();

    public void tcpClient$setSync(boolean var1);

    public FadeUtils tcpClient$getFade();

    public void tcpClient$setFade(FadeUtils var1);
}

