package io.github.pkeppeler.deepcharter.colony.plinth;

import io.github.pkeppeler.deepcharter.economy.Economy;

/** Server entry point for the find sets (#1878), called from {@code ColonyInit}: one line per part. */
public final class PlinthInit {
    private PlinthInit() {}

    public static void init() {
        Economy.load(FindSetPrices.class);
        PlinthRegistry.register();
        FindSets.init();
        FirstColonyVault.init();
    }
}
