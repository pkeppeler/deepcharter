package io.github.pkeppeler.deepcharter.client.transmission;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.suit.SuitGaugeHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.creature.BossFightFlag;
import io.github.pkeppeler.deepcharter.creature.HeldFlag;
import io.github.pkeppeler.deepcharter.pod.HullAlarm;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;

/**
 * When a transmission waits so as not to be in the way (#2752): the local player, or the pod they are in, has a
 * creature on it or a boss's fight round them, lies wrecked, or has a warning up that costs life or hull. A
 * screen holds it too, in {@link TransmissionOverlay#tick}.
 */
final class TransmissionWait {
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
        // The server's answers to whether a creature has hold of them or their pod, and whether a boss fights them.
        return HeldFlag.on(player) || BossFightFlag.on(player);
    }
}
