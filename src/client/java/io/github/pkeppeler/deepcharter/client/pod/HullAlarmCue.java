package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.pod.HullAlarm;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.OptionalInt;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;

/**
 * Sounds the low-hull alarm (#1664) for the pilot of a pod whose hull is at or under the share the hull gauge warns
 * from ({@link CockpitLook#hullLowFraction}), so the sound and the gauge turn together, at the pace {@link HullAlarm}
 * sets, quicker as the hull empties, near a layer floor or not: the signal decay takes the readouts, never this.
 */
public final class HullAlarmCue {
    /** Over the drill and over every other warning, and no louder than a charge going off. */
    private static final float VOLUME = 0.54f;

    private static final HullAlarm.Pacer PACER = new HullAlarm.Pacer();

    private HullAlarmCue() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(HullAlarmCue::tick);
    }

    private static void tick(Minecraft client) {
        OptionalInt interval = client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && PodSeat.showsPodStatus(pod, client.player)
                ? HullAlarm.intervalTicks(
                        pod.hull(), pod.maxHull(), CockpitLook.current().hullLowFraction())
                : OptionalInt.empty();
        if (PACER.tick(interval)) {
            client.getSoundManager()
                    .play(SimpleSoundInstance.forUI(DeepSound.ALARM_HULL_CRITICAL.event(), 1.0f, VOLUME));
        }
    }
}
