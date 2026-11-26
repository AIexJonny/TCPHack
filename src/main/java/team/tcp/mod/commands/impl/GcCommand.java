// 反编译来源：CFR 0.152
package team.tcp.mod.commands.impl;

import team.tcp.mod.commands.Command;
import java.util.List;

public class GcCommand
extends Command {
    public GcCommand() {
        super("gc", "");
    }

    @Override
    public void runCommand(String[] parameters) {
        System.gc();
    }

    @Override
    public String[] getAutocorrect(int count, List<String> seperated) {
        return null;
    }
}

