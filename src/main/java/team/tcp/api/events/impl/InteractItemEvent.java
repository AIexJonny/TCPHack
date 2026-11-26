// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import team.tcp.api.events.Event;
import net.minecraft.util.Hand;

public class InteractItemEvent
extends Event {
    private static final InteractItemEvent INSTANCE = new InteractItemEvent();
    public Hand hand;

    private InteractItemEvent() {
    }

    public static InteractItemEvent getPre(Hand hand) {
        InteractItemEvent.INSTANCE.hand = hand;
        InteractItemEvent.INSTANCE.stage = Event.Stage.Pre;
        INSTANCE.setCancelled(false);
        return INSTANCE;
    }

    public static InteractItemEvent getPost(Hand hand) {
        InteractItemEvent.INSTANCE.hand = hand;
        InteractItemEvent.INSTANCE.stage = Event.Stage.Post;
        return INSTANCE;
    }
}

