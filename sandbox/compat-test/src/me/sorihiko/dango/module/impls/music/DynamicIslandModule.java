package me.sorihiko.dango.module.impls.music;

import me.sorihiko.dango.module.Module;
import me.sorihiko.dango.module.values.FloatValue;

public class DynamicIslandModule extends Module {
    private final FloatValue scale;

    public DynamicIslandModule(boolean enabled, float scale) {
        super("DynamicIsland", enabled);
        this.scale = new FloatValue(0.6f, 1.6f, scale, 2);
    }
}
