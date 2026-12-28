package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.client.pod.PodGeoRenderer;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

/**
 * Draws {@link OddPods#CREWED}, the four-seat chassis (#713), as a Hauler, whose frame it has, so a client test can sit
 * in it. It goes when a pod of the game has a fitter's seat.
 */
public final class OddPodsClient implements ClientModInitializer {
    // Fabric deprecated EntityRendererRegistry; vanilla EntityRenderers.register is private
    @SuppressWarnings("deprecation")
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(OddPods.CREWED_TYPE, context -> new PodGeoRenderer(context, Chassis.HAULER));
    }
}
