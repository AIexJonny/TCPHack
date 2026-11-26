// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.tcp;
import team.tcp.api.utils.TranslationDict;
import team.tcp.mod.commands.Command;
import team.tcp.mod.modules.Module;
import java.util.ArrayList;
import java.util.List;

public class ToggleCommand
extends Command {
    public ToggleCommand() {
        super("toggle", "[module]");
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
            this.sendChatMessage(TranslationDict.tr("\u00a7cUnknown module", "\u00a7c\u672a\u77e5\u6a21\u5757"));
            return;
        }
        module.toggle();
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        if (count == 1) {
            String input = seperated.getLast().toLowerCase();
            ArrayList<String> correct = new ArrayList<String>();
            for (Module x : tcp.MODULE.getModules()) {
                if (!input.equalsIgnoreCase(tcp.getPrefix() + "toggle") && !x.getName().toLowerCase().startsWith(input)) continue;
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
