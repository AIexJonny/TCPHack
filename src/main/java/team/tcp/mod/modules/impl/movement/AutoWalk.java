// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.movement;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.UpdateEvent;
import team.tcp.api.utils.path.BaritoneUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.EnumSetting;

public class AutoWalk
extends Module {
    public static AutoWalk INSTANCE;
    /** 公开以便其它模块（如扫图）按需切到「一直按前进」——与 {@code ElytraFly.mode} 同样处理 */
    public final EnumSetting<Mode> mode = this.add(new EnumSetting<Mode>("Mode", Mode.Forward));
    boolean start = false;

    public AutoWalk() {
        super("AutoWalk", Module.Category.Movement);
        this.setChinese("\u81ea\u52a8\u524d\u8fdb");
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        this.start = false;
    }

    @Override
    public void onLogout() {
        this.disable();
    }

    @EventListener
    public void onUpdate(UpdateEvent event) {
        if (this.mode.is(Mode.Forward)) {
            AutoWalk.mc.options.forwardKey.setPressed(true);
        } else if (this.mode.is(Mode.Path)) {
            if (!this.start) {
                BaritoneUtil.forward();
                this.start = true;
            } else if (!BaritoneUtil.isActive()) {
                this.disable();
            }
        }
    }

    @Override
    public void onDisable() {
        BaritoneUtil.cancelEverything();
    }

    public boolean forward() {
        return this.isOn() && this.mode.is(Mode.Forward);
    }

    public static enum Mode {
        Forward,
        Path;

    }
}

