// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import team.tcp.api.events.Event;
import net.minecraft.util.Hand;

public class InteractBlockEvent
extends Event {
    private static final InteractBlockEvent INSTANCE = new InteractBlockEvent();
    public Hand hand;

    private InteractBlockEvent() {
    }

    public static InteractBlockEvent getPre(Hand hand) {
        InteractBlockEvent.INSTANCE.hand = hand;
        InteractBlockEvent.INSTANCE.stage = Event.Stage.Pre;
        INSTANCE.setCancelled(false);
        return INSTANCE;
    }

    public static InteractBlockEvent getPost(Hand hand) {
        InteractBlockEvent.INSTANCE.hand = hand;
        InteractBlockEvent.INSTANCE.stage = Event.Stage.Post;
        return INSTANCE;
    }
}

