// F:/TCPHack/tools/obf-test/src/lib/demo/mc/Entity.java
package demo.mc;

/**
 * 假装这是 Minecraft 的 {@code Entity}。
 *
 * <p>混淆时它属于 {@code -libraryjars}（只读不写），所以它的方法名**永远不变**。
 * 这正是危险来源：mod 里"覆盖"它的方法一旦被改名，引擎按老名字回调就会掉进父类实现。
 */
public class Entity {
    public String kind;

    public Entity(String kind) {
        this.kind = kind;
    }

    public String speak() {
        return "entity:" + this.kind;
    }
}
