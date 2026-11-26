// 反编译来源：CFR 0.152
package team.tcp.api.events.eventbus;

public interface IListener {
    public void call(Object var1);

    public Class<?> getTarget();

    public int getPriority();

    public boolean isStatic();
}

