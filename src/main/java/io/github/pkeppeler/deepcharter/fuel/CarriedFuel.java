package io.github.pkeppeler.deepcharter.fuel;

import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import net.minecraft.world.entity.player.Player;

/**
 * The fuel in a player's pack, as far as it decides how they get it into a pod: the one rule behind every line that
 * tells a rider or a rescuer what to do with a dry or nearly dry pod. The pack is synced, so both sides answer the
 * same.
 */
public enum CarriedFuel {
    /** Coal, charcoal or biofuel: the pod's fuel slot takes it from the seat, so it comes before a can. */
    SOLID,
    /** No solid fuel, and a {@link FuelCan} with fuel in it: poured from outside the pod. */
    CAN,
    /** Nothing: somebody has to bring some. */
    NONE;

    public static CarriedFuel of(Player player) {
        if (player.getInventory().contains(stack -> stack.is(PodFuelItems.TAG))) {
            return SOLID;
        }
        return FuelCan.carriesFuel(player) ? CAN : NONE;
    }
}
