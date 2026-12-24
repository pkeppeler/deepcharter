package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.economy.Economy;

/** The pads feature. */
public final class PadInit {
    private PadInit() {}

    public static void init() {
        Economy.load(PadPrices.class);
        PadRegistry.register();
        PadPlates.init();
        PadTerminals.init();
        PadCountdown.init();
    }
}
