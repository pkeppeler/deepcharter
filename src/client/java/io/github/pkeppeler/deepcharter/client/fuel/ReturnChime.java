package io.github.pkeppeler.deepcharter.client.fuel;

import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import org.jspecify.annotations.Nullable;

/**
 * The tier 2 return gauge's point-of-no-return chime (#1275): once, in the cab, when the tank falls to near the fuel
 * the climb home takes ({@link ReturnGauge#chimes}), for the pilot, who sees the pod's gauges and hears the low-fuel
 * beep ({@link PodSeat#showsPodStatus}). It sounds again only after the tank has been well clear of the mark.
 */
public final class ReturnChime {
    /** The pod the chime last watched: a new seat starts armed. */
    private static @Nullable UUID watched;

    private static boolean armed = true;

    private ReturnChime() {}

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(ReturnChime::tick);
    }

    private static void tick(Minecraft client) {
        if (client.player == null
                || !(client.player.getVehicle() instanceof PodEntity pod)
                || !PodSeat.showsPodStatus(pod, client.player)
                || pod.stranded()) {
            watched = null;
            armed = true;
            return;
        }
        if (!pod.getUUID().equals(watched)) {
            watched = pod.getUUID();
            armed = true;
        }
        Optional<ReturnGauge.Mark> mark = ReturnGauge.mark(pod);
        if (mark.isEmpty()) {
            return;
        }
        if (ReturnGauge.chimes(armed, pod.fuel(), mark.get())) {
            armed = false;
            client.getSoundManager().play(SimpleSoundInstance.forUI(DeepSound.FUEL_RETURN_CHIME.event(), 1.0f));
        } else if (!armed && ReturnGauge.rearms(pod.fuel(), mark.get())) {
            armed = true;
        }
    }
}
