// F:/TCPHack/tools/obf-test/src/app/demo/mod/Sub.java
package demo.mod;

import demo.mc.Behavior;
import demo.mc.Living;

/**
 * 假装这是我们的一个模块 / 实体类，同时触发三种"改名就坏"的场景：
 *
 * <ol>
 *   <li>{@link #speak()} 覆盖库方法 → 改名后引擎回调会掉进 {@code Living.speak()}</li>
 *   <li>{@link #behave()} 实现库接口 → 改名后直接不再实现该接口</li>
 *   <li>{@code counter} 字段被字符串反射 → 改名后反射找不到（已知取舍，见 README）</li>
 * </ol>
 */
public class Sub extends Living implements Behavior {
    /** 被 {@code Main} 用 getDeclaredField("counter") 反射读取。 */
    private int counter = 0;

    public Sub() {
        super("player");
    }

    /** 覆盖库方法：**必须保名**，否则 Override 失效。 */
    @Override
    public String speak() {
        return "sub:" + this.kind;
    }

    /** 实现库接口：**必须保名**，否则 AbstractMethodError。 */
    @Override
    public String behave() {
        return "impl";
    }

    /** 纯内部方法：没有外部调用者，**应该被改名**。 */
    public String local() {
        return "local";
    }
}
