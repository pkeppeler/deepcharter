package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/** Whose name tag the player does not see (#713). */
public final class CrewNames {
    private CrewNames() {}

    /**
     * Whether {@code rider} shares the pod that the player looks out of from their own seat, a chase view that has gone
     * to the eyes for want of room included ({@link PodChase#cameraAtEyes}). From behind the pod and from outside the
     * names stay.
     */
    public static boolean hides(Minecraft client, Entity rider) {
        return !client.gameRenderer.mainCamera().isDetached()
                && client.player != null
                && client.getCameraEntity() == client.player
                && client.player.getVehicle() instanceof PodEntity pod
                && rider.getVehicle() == pod;
    }
}
