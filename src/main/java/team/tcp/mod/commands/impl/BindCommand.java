// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.Module;
import java.util.ArrayList;
import java.util.List;

public class BindCommand
extends Command {
    public BindCommand() {
        super("bind", "[module] [key]");
    }

    @Override
    public void runCommand(String[] parameters) {
        if (parameters.length == 0) {
            this.sendUsage();
            return;
        }
        String moduleName = parameters[0];
        Module module = tcp.MODULE.getModuleByName(moduleName);
        if (module == null) {
            this.sendChatMessage(TranslationDict.tr("\u00a74Unknown module!", "\u00a74\u672a\u77e5\u6a21\u5757\uff01"));
            return;
        }
        if (parameters.length == 1) {
            this.sendChatMessage(TranslationDict.tr("\u00a7fPlease specify a \u00a7bkey\u00a7f.", "\u00a7f\u8bf7\u6307\u5b9a\u6709\u6548\u7684 \u00a7b\u6309\u952e\u00a7f\u3002"));
            return;
        }
        String rkey = parameters[1];
        if (rkey == null) {
            this.sendChatMessage(TranslationDict.tr("\u00a74Unknown Error", "\u00a74\u672a\u77e5\u9519\u8bef"));
            return;
        }
        if (module.setBind(rkey.toUpperCase())) {
            this.sendChatMessage(TranslationDict.tr("\u00a7fBind for \u00a7r", "\u00a7f\u4e3a \u00a7r") + module.getName() + TranslationDict.tr("\u00a7f set to \u00a7r", "\u00a7f \u7ed1\u5b9a\u4e3a \u00a7r") + rkey.toUpperCase());
        }
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        if (count == 1) {
            String input = seperated.getLast().toLowerCase();
            ArrayList<String> correct = new ArrayList<String>();
            for (Module x : tcp.MODULE.getModules()) {
                if (!input.equalsIgnoreCase(tcp.getPrefix() + "bind") && !x.getName().toLowerCase().startsWith(input)) continue;
                correct.add(x.getName());
            }
            int numCmds = correct.size();
            String[] commands = new String[numCmds];
            int i = 0;
            for (String x : correct) {
                commands[i++] = x;
            }
            return commands;
        }
        return null;
    }
}
