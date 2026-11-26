// 反编译来源：CFR 0.152
package team.tcp.api.events.impl;

import team.tcp.api.events.Event;
import net.minecraft.client.particle.Particle;

public class ParticleEvent
extends Event {
    private static final ParticleEvent instance = new ParticleEvent();
    public Particle particle;

    public static ParticleEvent get(Particle particle) {
        ParticleEvent.instance.particle = particle;
        instance.setCancelled(false);
        return instance;
    }
}

