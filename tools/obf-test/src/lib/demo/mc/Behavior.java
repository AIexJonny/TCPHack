// F:/TCPHack/tools/obf-test/src/lib/demo/mc/Behavior.java
package demo.mc;

/**
 * 假装这是 Minecraft / Fabric 的一个接口。
 *
 * <p>比继承更狠：实现方法被改名后，子类就**不再实现**这个接口了，
 * 运行期表现为 {@code AbstractMethodError} 而不是"结果不对"。
 */
public interface Behavior {
    String behave();

    default String fallback() {
        return "default";
    }
}
