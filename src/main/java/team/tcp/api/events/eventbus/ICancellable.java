// 反编译来源：CFR 0.152
package team.tcp.api.events.eventbus;

public interface ICancellable {
    default public void cancel() {
        this.setCancelled(true);
    }

    public boolean isCancelled();

    public void setCancelled(boolean var1);
}

