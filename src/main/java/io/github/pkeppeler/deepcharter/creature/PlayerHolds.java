package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import net.minecraft.server.level.ServerPlayer;

/**
 * Whether something has hold of a player. A line that can wait asks this before it takes the action bar, where the
 * line that says how to get free stands.
 */
public final class PlayerHolds {
    private PlayerHolds() {}

    /** Whether a creature holds {@code player} or the pod they ride. */
    public static boolean any(ServerPlayer player) {
        return anyButARecoveryUnit(player)
                || RecoveryUnits.shackles(player)
                || (player.getVehicle() instanceof PodEntity pod && RecoveryUnits.holds(pod));
    }

    /** The same without a Recovery unit, which asks this itself: it gives way to all the others. */
    public static boolean anyButARecoveryUnit(ServerPlayer player) {
        return Hush.isHeld(player)
                || LamplessFigure.holds(player.level(), player)
                || Tally.clamps(player)
                || SuitLimpet.on(player)
                || (player.getVehicle() instanceof PodEntity pod && Undertow.coils(pod) > 0);
    }
}
