// F:/TCPHack/tools/obf-test/src/app/demo/mod/Tick.java
package demo.mod;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 假装这是 {@code @EventListener}：运行期由反射读取。 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Tick {
}
