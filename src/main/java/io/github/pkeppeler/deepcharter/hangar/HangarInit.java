package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.economy.Economy;

/**
 * Server entry point for the hangar feature, called from DeepCharter. Issues: #77.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class HangarInit {
    private HangarInit() {}

    public static void init() {
        Economy.load(HangarPrices.class);
        HangarRegistry.register();
        HangarCommands.init();
        CatalystShop.init();
        TowJob.register();
        WreckMarkers.register();
    }
}
