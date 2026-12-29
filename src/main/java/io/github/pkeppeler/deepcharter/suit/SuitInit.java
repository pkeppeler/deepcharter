package io.github.pkeppeler.deepcharter.suit;

import io.github.pkeppeler.deepcharter.economy.Economy;

/**
 * Server entry point for the suit feature, called from DeepCharter. Issues: #993, #1064.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class SuitInit {
    private SuitInit() {}

    public static void init() {
        Economy.load(SuitTrack.class);
        SuitRegistry.register();
        SuitTicker.init();
        HeatBelow.init();
        OutpostRisks.init();
        SuitShop.init();
    }
}
