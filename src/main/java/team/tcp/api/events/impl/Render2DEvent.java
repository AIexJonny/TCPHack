// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import net.minecraft.client.gui.DrawContext;

public class Render2DEvent {
    private static final Render2DEvent INSTANCE = new Render2DEvent();
    public DrawContext drawContext;
    public float tickDelta;

    public static Render2DEvent get(DrawContext drawContext, float tickDelta) {
        Render2DEvent.INSTANCE.drawContext = drawContext;
        Render2DEvent.INSTANCE.tickDelta = tickDelta;
        return INSTANCE;
    }
}

