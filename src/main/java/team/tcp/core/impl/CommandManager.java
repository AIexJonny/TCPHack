// 反编译来源：CFR 0.152
package team.tcp.core.impl;

import team.tcp.tcp;
import team.tcp.api.interfaces.IChatHudHook;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.Wrapper;
import team.tcp.mod.commands.Command;
import team.tcp.mod.commands.impl.AimCommand;
import team.tcp.mod.commands.impl.BindCommand;
import team.tcp.mod.commands.impl.BindsCommand;
import team.tcp.mod.commands.impl.CleanerCommand;
import team.tcp.mod.commands.impl.ClipCommand;
import team.tcp.mod.commands.impl.FakePlayerCommand;
import team.tcp.mod.commands.impl.FriendCommand;
import team.tcp.mod.commands.impl.GamemodeCommand;
import team.tcp.mod.commands.impl.GcCommand;
import team.tcp.mod.commands.impl.IslandCommand;
import team.tcp.mod.commands.impl.KitCommand;
import team.tcp.mod.commands.impl.LoadCommand;
import team.tcp.mod.commands.impl.BlockCommand;
import team.tcp.mod.commands.impl.MarkCommand;
import team.tcp.mod.commands.impl.PathCommand;
import team.tcp.mod.commands.impl.PeekCommand;
import team.tcp.mod.commands.impl.PingCommand;
import team.tcp.mod.commands.impl.PrefixCommand;
import team.tcp.mod.commands.impl.RejoinCommand;
import team.tcp.mod.commands.impl.ReloadCommand;
import team.tcp.mod.commands.impl.SaveCommand;
import team.tcp.mod.commands.impl.SeedCommand;
import team.tcp.mod.commands.impl.SetCommand;
import team.tcp.mod.commands.impl.TCommand;
import team.tcp.mod.commands.impl.TeleportCommand;
import team.tcp.mod.commands.impl.ToggleCommand;
import team.tcp.mod.commands.impl.TradeCommand;
import team.tcp.mod.commands.impl.WatermarkCommand;
import team.tcp.mod.commands.impl.XrayCommand;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.ClientSetting;
import java.util.HashMap;
import net.minecraft.text.Text;

public class CommandManager
implements Wrapper {
    private final HashMap<String, Command> commands = new HashMap();

    public CommandManager() {
        this.init();
    }

    public void init() {
        this.registerCommand(new AimCommand());
        this.registerCommand(new BindCommand());
        this.registerCommand(new BindsCommand());
        this.registerCommand(new CleanerCommand());
        this.registerCommand(new ClipCommand());
        this.registerCommand(new FakePlayerCommand());
        this.registerCommand(new FriendCommand());
        this.registerCommand(new XrayCommand());
        this.registerCommand(new GamemodeCommand());
        this.registerCommand(new KitCommand());
        this.registerCommand(new LoadCommand());
        this.registerCommand(new PingCommand());
        this.registerCommand(new PrefixCommand());
        this.registerCommand(new RejoinCommand());
        this.registerCommand(new ReloadCommand());
        this.registerCommand(new SaveCommand());
        this.registerCommand(new TeleportCommand());
        this.registerCommand(new TCommand());
        this.registerCommand(new ToggleCommand());
        this.registerCommand(new TradeCommand());
        this.registerCommand(new WatermarkCommand());
        this.registerCommand(new PeekCommand());
        this.registerCommand(new GcCommand());
        this.registerCommand(new SetCommand());
        this.registerCommand(new SeedCommand());
        this.registerCommand(new PathCommand());
        this.registerCommand(new MarkCommand());
        this.registerCommand(new BlockCommand());
        this.registerCommand(new IslandCommand());
    }

    public static void sendMessage(String message) {
        mc.execute(() -> {
            if (Module.nullCheck()) {
                return;
            }
            if (ClientSetting.INSTANCE.messageStyle.getValue() == ClientSetting.Style.Earth) {
                CommandManager.mc.inGameHud.getChatHud().addMessage(Text.of((String)message));
                return;
            }
            if (ClientSetting.INSTANCE.messageStyle.getValue() == ClientSetting.Style.Moon) {
                CommandManager.mc.inGameHud.getChatHud().addMessage(Text.of((String)("\u00a7f[\u00a7b" + ClientSetting.INSTANCE.hackName.getValue() + "\u00a7f] " + message)));
                return;
            }
            ((IChatHudHook)CommandManager.mc.inGameHud.getChatHud()).tcpClient$addMessage(Text.of((String)(ClientSetting.INSTANCE.hackName.getValue() + "\u00a7f " + message)));
        });
    }

    public static void sendMessageId(String message, int id) {
        mc.execute(() -> {
            if (Module.nullCheck()) {
                return;
            }
            if (ClientSetting.INSTANCE.messageStyle.getValue() == ClientSetting.Style.Earth) {
                ((IChatHudHook)CommandManager.mc.inGameHud.getChatHud()).tcpClient$addMessage(Text.of((String)message), id);
                return;
            }
            if (ClientSetting.INSTANCE.messageStyle.getValue() == ClientSetting.Style.Moon) {
                ((IChatHudHook)CommandManager.mc.inGameHud.getChatHud()).tcpClient$addMessage(Text.of((String)("\u00a7f[\u00a7b" + ClientSetting.INSTANCE.hackName.getValue() + "\u00a7f] " + message)), id);
                return;
            }
            ((IChatHudHook)CommandManager.mc.inGameHud.getChatHud()).tcpClient$addMessage(Text.of((String)(ClientSetting.INSTANCE.hackName.getValue() + "\u00a7f " + message)), id);
        });
    }

    public static void sendChatMessageWidthIdNoSync(String message, int id) {
        mc.execute(() -> {
            if (Module.nullCheck()) {
                return;
            }
            ((IChatHudHook)CommandManager.mc.inGameHud.getChatHud()).tcpClient$addMessageOutSync(Text.of((String)("\u00a7f" + message)), id);
        });
    }

    private void registerCommand(Command command) {
        this.commands.put(command.getName(), command);
    }

    public Command getCommandBySyntax(String string) {
        return this.commands.get(string);
    }

    public HashMap<String, Command> getCommands() {
        return this.commands;
    }

    public void command(String[] commandIn) {
        Command command = this.commands.get(commandIn[0].substring(tcp.getPrefix().length()).toLowerCase());
        if (command == null) {
            CommandManager.sendMessage(TranslationDict.tr("\u00a74Invalid Command!", "\u00a74\u65e0\u6548\u547d\u4ee4\uff01"));
        } else {
            String[] parameterList = new String[commandIn.length - 1];
            System.arraycopy(commandIn, 1, parameterList, 0, commandIn.length - 1);
            if (parameterList.length == 1 && parameterList[0].equals("help")) {
                // 命令自己实现了中文帮助就用它的，没实现才退回一行语法提示
                if (!command.handleHelp()) {
                    command.sendUsage();
                }
                return;
            }
            command.runCommand(parameterList);
        }
    }
}

