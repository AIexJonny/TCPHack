// 反编译来源：CFR 0.152
package team.tcp.mod.commands;

import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.Wrapper;
import team.tcp.core.impl.CommandManager;
import java.util.List;
import java.util.Objects;

public abstract class Command
implements Wrapper {
    protected final String name;
    protected final String syntax;

    public Command(String name, String syntax) {
        this.name = Objects.requireNonNull(name);
        this.syntax = Objects.requireNonNull(syntax);
    }

    public String getName() {
        return this.name;
    }

    public String getSyntax() {
        return this.syntax;
    }

    public abstract void runCommand(String[] var1);

    public abstract String[] getAutocorrect(int var1, List<String> var2);

    /**
     * 命令自己的 help 实现（;xxx help 会先问这里）。
     *
     * 返回 true 表示已经输出过内容，CommandManager 不再补一句笼统的
     * 「参数错误 ;xxx 语法」；默认 false，保持老命令的原行为。
     */
    public boolean handleHelp() {
        return false;
    }

    public void sendUsage() {
        this.sendChatMessage(TranslationDict.tr("\u00a74Parameter error \u00a7r", "\u00a74\u53c2\u6570\u9519\u8bef \u00a7r") + tcp.getPrefix() + this.getName() + " \u00a77" + this.getSyntax());
    }

    public void sendChatMessage(String message) {
        CommandManager.sendMessage(message);
    }
}
