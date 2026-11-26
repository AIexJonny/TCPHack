// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/player/PacketMineConfirmation.java
package team.tcp.mod.modules.impl.player;

import java.util.Objects;

/** 只保留当前主副两个目标的服务端状态；本地 SetAir 与序列 ACK 均不构成破坏确认。 */
final class PacketMineConfirmation<T> {
    private T primary;
    private T secondary;
    private boolean primaryAir;
    private boolean secondaryAir;

    void track(T primary, T secondary) {
        if (!Objects.equals(this.primary, primary)) primaryAir = false;
        if (!Objects.equals(this.secondary, secondary)) secondaryAir = false;
        this.primary = primary;
        this.secondary = secondary;
    }

    void update(T pos, boolean air) {
        if (pos != null && pos.equals(primary)) primaryAir = air;
        if (pos != null && pos.equals(secondary)) secondaryAir = air;
    }

    boolean primaryAir() { return primaryAir; }
    boolean secondaryAir() { return secondaryAir; }

    void reset() {
        primary = null;
        secondary = null;
        primaryAir = false;
        secondaryAir = false;
    }
}
