package io.github.pkeppeler.deepcharter.client.transmission;

import io.github.pkeppeler.deepcharter.client.creature.hush.ClientHush;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.suit.SuitGaugeHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import io.github.pkeppeler.deepcharter.creature.Tally;
import io.github.pkeppeler.deepcharter.pod.HullAlarm;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;

/**
 * When a transmission waits so as not to be in the way (#2752): the local player, or the pod they are in, has a
 * creature on it, lies wrecked, or has a warning up that costs life or hull. A screen holds it too, in
 * {@link TransmissionOverlay#tick}.
 */
final class TransmissionWait {
    /** Blocks round the player or pod in which a clamped Tally, or a lobe of the Hush, is on them. */
    private static final double ON_THEM = 1.5;

    private static final double HUSH_REACH = 6;

    private TransmissionWait() {}

    static boolean holds(Minecraft client) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null || level == null) {
            return false;
        }
        if (player.getVehicle() instanceof PodEntity pod) {
            if (Wrecks.isWreck(pod)
                    || HullAlarm.intervalTicks(
                                    pod.hull(),
                                    pod.maxHull(),
                                    CockpitLook.current().hullLowFraction())
                            .isPresent()
                    || PodStatusHud.readout(player, pod).stream().anyMatch(PodStatusHud.Line::threatens)) {
                return true;
            }
        } else if (SuitGaugeHud.gauge(client)
                .filter(gauge -> gauge.tone() == SuitGaugeHud.Tone.AMBER || gauge.tone() == SuitGaugeHud.Tone.RED)
                .isPresent()) {
            return true;
        }
        Entity body = player.getRootVehicle();
        // entity-query: only what stands against the player, which the client holds; one it does not hold is not on
        // them
        boolean clamped = !level.getEntitiesOfClass(
                        Tally.class, body.getBoundingBox().inflate(ON_THEM), Tally::isClamped)
                .isEmpty();
        return clamped
                || SuitLimpet.on(player)
                || LamplessFigure.holds(level, player)
                || ClientHush.reachesNear(body.getX(), body.getZ(), HUSH_REACH);
    }
}
