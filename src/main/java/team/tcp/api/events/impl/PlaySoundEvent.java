// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import team.tcp.api.events.Event;
import net.minecraft.client.sound.SoundInstance;

public class PlaySoundEvent
extends Event {
    private static final PlaySoundEvent INSTANCE = new PlaySoundEvent();
    public SoundInstance sound;

    public static PlaySoundEvent get(SoundInstance sound) {
        INSTANCE.setCancelled(false);
        PlaySoundEvent.INSTANCE.sound = sound;
        return INSTANCE;
    }
}

