// F:/TCPHack/tools/obf-test/src/lib/demo/mc/Brain.java
package demo.mc;

/**
 * 假装这是 Minecraft 引擎：它只会用**库里记录的名字**回调。
 *
 * <p>这个类是整套测试的关键——它是"调用方"，活在库侧，不受混淆影响。
 * 只要它拿到的结果不是子类的实现，就说明子类的覆盖方法被改名了。
 */
public final class Brain {
    private Brain() {
    }

    /** 按库里的虚方法表回调，模拟 Minecraft 每 tick 调用玩家实体。 */
    public static String tick(Entity entity) {
        return entity.speak();
    }

    /** 按接口回调，模拟 Fabric 事件 / 接口分发。 */
    public static String describe(Behavior behavior) {
        return behavior.behave();
    }
}
