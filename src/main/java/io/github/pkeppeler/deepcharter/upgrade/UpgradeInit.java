package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.economy.Economy;

/**
 * Server entry point for the upgrade feature, called from DeepCharter. Issues: #73.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class UpgradeInit {
    private UpgradeInit() {}

    public static void init() {
        Economy.load(UpgradePrices.class);
        UpgradeRegistry.register();
        PartFitting.init();
    }
}
