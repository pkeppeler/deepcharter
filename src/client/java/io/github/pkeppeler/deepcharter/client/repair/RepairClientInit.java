package io.github.pkeppeler.deepcharter.client.repair;

import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;

/**
 * Client entry point for the repair feature, called from DeepCharterClient. Issues: #70.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class RepairClientInit {
    private RepairClientInit() {}

    public static void init() {
        RepairClientRegistry.register();
        // The repair station's remembered tabs last while connected (#1617).
        ClientDisconnect.onLeave("repair station tabs", () -> RepairStationScreen.forgetTabs());
    }
}
