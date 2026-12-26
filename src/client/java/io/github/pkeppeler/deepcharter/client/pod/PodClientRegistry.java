package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodMovedPayload;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.gui.screens.MenuScreens;

public final class PodClientRegistry {
    private PodClientRegistry() {}

    // Fabric deprecated EntityRendererRegistry; vanilla EntityRenderers.register is private
    @SuppressWarnings("deprecation")
    public static void register() {
        // Every chassis draws with GeckoLib from its look file, so a new chassis is files only. The renderer is built
        // again on every resource reload.
        for (Chassis chassis : Chassis.drawn()) {
            EntityRendererRegistry.register(
                    PodRegistry.typeOf(chassis), context -> new PodGeoRenderer(context, chassis));
        }
        MenuScreens.register(PodMenu.TYPE, PodScreen::new);
        ClientPlayNetworking.registerGlobalReceiver(PodMovedPayload.TYPE, (payload, context) -> {
            if (context.client().gui.screen() instanceof PodScreen screen
                    && screen.getMenu().containerId == payload.containerId()) {
                screen.moved(payload.slot(), payload.line());
            }
        });
        TowChainRenderer.init();
        TetherLineRenderer.init();
        TowPickLineRenderer.init();
        HullArmRenderer.init();
    }
}
