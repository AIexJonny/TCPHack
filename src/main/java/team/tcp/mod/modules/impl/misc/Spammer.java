// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.misc;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.math.Timer;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Objects;
import java.util.Random;
import net.minecraft.client.network.PlayerListEntry;

public class Spammer
extends Module {
    private static String CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    public final BooleanSetting checkSelf = this.add(new BooleanSetting("CheckSelf", false));
    final StringSetting message = this.add(new StringSetting("Message", ""));
    private final Random random = new Random();
    private final SliderSetting randoms = this.add(new SliderSetting("Random", 3.0, 0.0, 20.0, 1.0));
    private final SliderSetting delay = this.add(new SliderSetting("Delay", 5.0, 0.0, 60.0, 0.1).setSuffix("s"));
    private final BooleanSetting tellMode = this.add(new BooleanSetting("RandomWhisper", false));
    private final BooleanSetting autoDisable = this.add(new BooleanSetting("AutoDisable", true));
    private final Timer timer = new Timer();

    public Spammer() {
        super("Spammer", Module.Category.Misc);
        this.setChinese("\u81ea\u52a8\u5237\u5c4f");
    }

    @Override
    public void onLogout() {
        if (this.autoDisable.getValue()) {
            this.disable();
        }
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        // 消息为空时直接不发。
        // 原逻辑只判断「随机后缀是否为空」，于是 Message 留空时会发送
        // 「空消息 + 随机串」，变成真正的公开聊天（玩家名会出现在所有人的聊天栏里）。
        // 随机后缀本身没有任何意义，不应在消息为空时单独发送。
        String base = this.message.getValue();
        if (base == null || base.trim().isEmpty()) {
            return;
        }
        if (!this.timer.passedS(this.delay.getValue())) {
            return;
        }
        this.timer.reset();
        Object randomString = this.generateRandomString(this.randoms.getValueInt());
        if (!((String)randomString).isEmpty()) {
            randomString = " " + (String)randomString;
        }
        if (this.tellMode.getValue()) {
            Collection players = mc.getNetworkHandler().getPlayerList();
            ArrayList list = new ArrayList(players);
            int size = list.size();
            if (size == 0) {
                return;
            }
            PlayerListEntry playerListEntry = (PlayerListEntry)list.get(this.random.nextInt(size));
            int i = 0;
            while (this.checkSelf.getValue() && Objects.equals(playerListEntry.getProfile().getName(), Spammer.mc.player.getGameProfile().getName())) {
                if (i > 50) {
                    return;
                }
                ++i;
                playerListEntry = (PlayerListEntry)list.get(this.random.nextInt(size));
            }
            mc.getNetworkHandler().sendChatCommand("tell " + playerListEntry.getProfile().getName() + " " + this.message.getValue() + (String)randomString);
        } else if (this.message.getValue().startsWith("/")) {
            mc.getNetworkHandler().sendCommand(this.message.getValue().replaceFirst("/", "") + (String)randomString);
        } else {
            mc.getNetworkHandler().sendChatMessage(this.message.getValue() + (String)randomString);
        }
    }

    private String generateRandomString(int LENGTH) {
        StringBuilder sb = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; ++i) {
            int index = this.random.nextInt(CHARACTERS.length());
            sb.append(CHARACTERS.charAt(index));
        }
        return sb.toString();
    }
}

