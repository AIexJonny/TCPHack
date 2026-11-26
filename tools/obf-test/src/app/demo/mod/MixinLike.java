// F:/TCPHack/tools/obf-test/src/app/demo/mod/MixinLike.java
package demo.mod;

/** 假装这是一个 Mixin 类：类名只出现在 mixins.json 的**字符串**里，改名就加载不到。 */
public class MixinLike {
    public static String ping() {
        return "mixin-ok";
    }
}
