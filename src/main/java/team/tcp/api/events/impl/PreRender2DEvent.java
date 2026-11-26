// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import net.minecraft.client.gui.DrawContext;

public class PreRender2DEvent {
    private static final PreRender2DEvent INSTANCE = new PreRender2DEvent();
    public DrawContext drawContext;

    public static PreRender2DEvent get(DrawContext drawContext) {
        PreRender2DEvent.INSTANCE.drawContext = drawContext;
        return INSTANCE;
    }
}

