package io.github.pkeppeler.deepcharter.client.repair;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/**
 * Client entry point for the repair feature, called from DeepCharterClient. Issues: #70.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class RepairClientInit {
    private RepairClientInit() {}

    public static void init() {
        RepairClientRegistry.register();
        // The repair station's remembered tabs last while connected (#1617).
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> RepairStationScreen.forgetTabs());
    }
}
