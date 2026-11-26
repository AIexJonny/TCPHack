// F:/TCPHack/tools/obf-test/src/app/demo/mod/Bus.java
package demo.mod;

import java.lang.reflect.Method;

/**
 * 假装这是 TCPHack 的 {@code EventBus}：用 {@code getDeclaredMethods()} +
 * 注解发现处理函数，再反射调用。
 *
 * <p>全程**不读方法名**——所以处理函数被改名是安全的，这个断言由本测试台验证。
 */
public final class Bus {
    private Bus() {
    }

    public static void dispatch(Listener listener, int value) {
        for (Method method : Listener.class.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(Tick.class)) {
                continue;
            }
            if (method.getParameterCount() != 1) {
                continue;
            }
            try {
                method.setAccessible(true);
                method.invoke(listener, Integer.valueOf(value));
            } catch (Exception e) {
                listener.log.append("EX:").append(e.getClass().getSimpleName());
            }
        }
    }
}
