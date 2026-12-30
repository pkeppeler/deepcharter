package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/** Whose name tag the player does not see (#713). */
public final class CrewNames {
    private CrewNames() {}

    /**
     * Whether {@code rider} shares the pod that the player rides in, in any view: from the chase view the names would
     * lie on the hull round the crosshair, over people it hides.
     */
    public static boolean hides(Minecraft client, Entity rider) {
        return client.player != null
                && client.player.getVehicle() instanceof PodEntity pod
                && rider.getVehicle() == pod;
    }
}
