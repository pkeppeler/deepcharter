package io.github.pkeppeler.deepcharter.market;

import io.github.pkeppeler.deepcharter.economy.Economy;

/**
 * Server entry point for the market feature, called from DeepCharter. Issues: #68.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class MarketInit {
    private MarketInit() {}

    public static void init() {
        Economy.load(WorkOrder.class);
        MarketRegistry.register();
        BrickworksNotice.init();
    }
}
