// F:/TCPHack/tools/obf-test/src/lib/demo/mc/Living.java
package demo.mc;

/** 假装这是 Minecraft 的 {@code LivingEntity}，位于继承链中间。 */
public class Living extends Entity {
    public Living(String kind) {
        super(kind);
    }

    @Override
    public String speak() {
        return "living:" + this.kind;
    }
}
