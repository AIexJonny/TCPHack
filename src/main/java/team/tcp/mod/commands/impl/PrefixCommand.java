// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.api.utils.TranslationDict;
import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.impl.client.ClientSetting;
import java.util.List;

public class PrefixCommand
extends Command {
    public PrefixCommand() {
        super("prefix", "[prefix]");
    }

    @Override
    public void runCommand(String[] parameters) {
        if (parameters.length == 0) {
            this.sendUsage();
            return;
        }
        if (parameters[0].startsWith("/")) {
            this.sendChatMessage(TranslationDict.tr("\u00a7fPlease specify a valid \u00a7bprefix.", "\u00a7f\u8bf7\u6307\u5b9a\u6709\u6548\u7684 \u00a7b\u524d\u7f00\u3002"));
            return;
        }
        ClientSetting.INSTANCE.prefix.setValue(parameters[0]);
        this.sendChatMessage(TranslationDict.tr("\u00a7bPrefix \u00a7fset to \u00a7e", "\u00a7b\u524d\u7f00 \u00a7f\u5df2\u8bbe\u7f6e\u4e3a \u00a7e") + parameters[0]);
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        return null;
    }
}

