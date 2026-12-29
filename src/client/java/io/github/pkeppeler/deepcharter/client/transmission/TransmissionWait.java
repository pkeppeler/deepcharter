package io.github.pkeppeler.deepcharter.client.transmission;

import io.github.pkeppeler.deepcharter.client.creature.hush.ClientHush;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.suit.SuitGaugeHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import io.github.pkeppeler.deepcharter.creature.Tally;
import io.github.pkeppeler.deepcharter.pod.HullAlarm;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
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

    private TransmissionWait() {}

    /**
     * Whether the suit's air on foot reads amber or red. A suit whose data cannot be read shows red for ever and warns
     * of nothing, so it holds nothing back.
     */
    private static boolean suitRunsOut(Minecraft client, LocalPlayer player) {
        if (player.getAttached(SuitRegistry.SUIT) instanceof Versioned.Unreadable<SuitState>
                || Versioned.readable(player, SuitRegistry.TRACKS).isEmpty()) {
            return false;
        }
        return SuitGaugeHud.gauge(client)
                .filter(gauge -> gauge.tone() == SuitGaugeHud.Tone.AMBER || gauge.tone() == SuitGaugeHud.Tone.RED)
                .isPresent();
    }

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
        } else if (suitRunsOut(client, player)) {
            return true;
        }
        Entity body = player.getRootVehicle();
        // entity-query: only what stands against the player, which the client holds
        boolean clamped = !level.getEntitiesOfClass(
                        Tally.class, body.getBoundingBox().inflate(ON_THEM), Tally::isClamped)
                .isEmpty();
        return clamped
                || SuitLimpet.on(player)
                || LamplessFigure.holds(level, player)
                || ClientHush.reachesNear(level, body.getBoundingBox());
    }
}
