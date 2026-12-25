package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook.DecayLook;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.SignalDecay;
import io.github.pkeppeler.deepcharter.pod.SignalDecay.Instrument;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;

/**
 * What the signal decay (#502) sounds like to the pilot, which is the one thing the decay does not take away: a crackle
 * on the line that comes faster the deeper the pod is, and the line running down when the cab goes dark. A pilot who
 * has lost every readout still hears that something is on the line, and the hull alarm ({@link HullAlarmCue}, which
 * sounds everywhere) that the hull is going.
 */
public final class SignalDecayCue {
    private static final float QUIET = 0.4f;
    private static final float LOW_PITCH = 0.7f;
    private static final float HIGH_PITCH = 1.1f;

    /** Heard over the drill: it says once that every readout is gone. */
    private static final float LOST_VOLUME = 1.0f;

    private static int sinceCrackle;
    private static boolean dark;

    private SignalDecayCue() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(SignalDecayCue::tick);
    }

    private static void tick(Minecraft client) {
        if (client.player == null
                || client.level == null
                || !(client.player.getVehicle() instanceof PodEntity pod)
                || !PodSeat.showsPodStatus(pod, client.player)) {
            reset();
            return;
        }
        double intensity = SignalDecay.intensity(pod);
        if (intensity <= 0) {
            reset();
            return;
        }
        DecayLook decay = CockpitLook.current().decay();
        long seed = pod.getUUID().getLeastSignificantBits();
        if (intensity >= 1 && !dark) {
            client.getSoundManager()
                    .play(SimpleSoundInstance.forUI(DeepSound.POD_SIGNAL_LOST.event(), 1.0f, LOST_VOLUME));
        }
        dark = intensity >= 1;
        double interval = decay.cueSlowTicks() + (decay.cueFastTicks() - decay.cueSlowTicks()) * intensity;
        // The gap varies from crackle to crackle, the same way for every pilot at one tick: from half to one and a
        // half intervals.
        if (++sinceCrackle
                >= interval * (0.5 + SignalDecay.jump(Instrument.SCANNER, seed, client.level.getGameTime()))) {
            sinceCrackle = 0;
            client.getSoundManager()
                    .play(SimpleSoundInstance.forUI(
                            DeepSound.POD_SIGNAL_CRACKLE.event(),
                            (float) (LOW_PITCH + (HIGH_PITCH - LOW_PITCH) * intensity),
                            (float) (QUIET + (1 - QUIET) * intensity)));
        }
    }

    private static void reset() {
        sinceCrackle = 0;
        dark = false;
    }
}
