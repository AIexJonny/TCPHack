// F:/TCPHack/tools/obf-test/src/app/demo/mod/Listener.java
package demo.mod;

/** 假装这是一个模块：{@code onUpdate} 是注解驱动的处理函数。 */
public class Listener {
    /** 处理函数往这里写结果；字段会一起被改名，验证"同类内引用自洽"。 */
    public final StringBuilder log = new StringBuilder();

    @Tick
    public void onUpdate(Integer value) {
        this.log.append("handled:").append(value);
    }
}
