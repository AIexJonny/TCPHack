// F:/TCPHack/tools/obf-test/src/app/demo/mod/Main.java
package demo.mod;

import demo.mc.Brain;
import java.lang.reflect.Field;

/**
 * 测试台入口：打印一组 {@code KEY=VALUE}，由 run.ps1 逐行比对。
 *
 * <p>每个场景**独立 try/catch**，任何一项炸掉都只影响它自己那一行——
 * 这很重要：混淆出问题时最常见的就是 {@code AbstractMethodError} /
 * {@code NoSuchMethodError}，如果让异常冒到 main 外面，JVM 会在退出时丢掉
 * 还没 flush 的 stdout，后面几项的结论就全看不到了。
 */
public final class Main {
    private Main() {
    }

    /** 一个待验证的场景。 */
    @FunctionalInterface
    private interface Probe {
        String run() throws Exception;
    }

    private static void report(String key, Probe probe) {
        String value;
        try {
            value = probe.run();
        } catch (Throwable t) {
            value = "ERROR(" + t.getClass().getSimpleName() + ")";
        }
        System.out.println(key + "=" + value);
    }

    public static void main(String[] args) {
        Sub sub = new Sub();

        // 1) 覆盖库方法：由库侧 Brain 回调（模拟 Minecraft 每 tick 调我们的子类）
        report("OVERRIDE", () -> Brain.tick(sub));

        // 2) 实现库接口：同样由库侧回调（坏了会抛 AbstractMethodError）
        report("IFACE", () -> Brain.describe(sub));

        // 3) 纯内部调用：改名后必须依然自洽
        report("LOCAL", sub::local);

        // 4) 枚举：按字符串名存取（对应 ConfigManager 的 Enum.name()）
        report("ENUM", () -> Mode.valueOf("BETA").name());

        // 5) 注解总线：反射发现 + 反射调用处理函数
        report("EVENT", () -> {
            Listener listener = new Listener();
            Bus.dispatch(listener, 42);
            return listener.log.toString();
        });

        // 6) 入口点：由外部字符串加载（模拟 fabric.mod.json 的 entrypoints）
        report("ENTRY", () -> Class.forName("demo.mod.Main").getSimpleName());

        // 7) Mixin：由外部字符串加载（模拟 tcp.mixins.json）
        report("MIXIN", () -> {
            Class<?> mixin = Class.forName("demo.mod.MixinLike");
            return String.valueOf(mixin.getMethod("ping").invoke(null));
        });

        // 8) 对自己成员做**字面量**字符串反射。
        //    ProGuard 会识别 Class.getDeclaredField("常量") 这种模式，
        //    并把字符串一起改写成新名字 —— 所以这一项**应该**和基线一致。
        report("FIELD_REFLECT", () -> {
            Field field = Sub.class.getDeclaredField("counter");
            field.setAccessible(true);
            return String.valueOf(field.getInt(sub));
        });

        // 9) 对自己成员做**运行期拼接**的字符串反射。
        //    这是真实边界：ProGuard 静态看不到最终字符串，改不了；
        //    成员一旦改名，这里必然抛 NoSuchFieldException。
        //    TCPHack 的 XaeroWaypointBridge.getMethod(name, ...) 就是这种形态。
        report("FIELD_REFLECT_DYN", () -> {
            String name = String.join("", "coun", "ter");
            Field field = Sub.class.getDeclaredField(name);
            field.setAccessible(true);
            return String.valueOf(field.getInt(sub));
        });
    }
}
