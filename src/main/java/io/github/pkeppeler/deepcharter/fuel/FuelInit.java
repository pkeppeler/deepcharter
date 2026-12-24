package io.github.pkeppeler.deepcharter.fuel;

import io.github.pkeppeler.deepcharter.economy.Economy;

/**
 * Server entry point for the fuel feature, called from DeepCharter. Issues: #69.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class FuelInit {
    private FuelInit() {}

    public static void init() {
        Economy.load(FuelPrices.class);
        FuelRegistry.register();
        FuelPump.init();
        CoolantPump.init();
        ReserveTank.init();
        FuelCan.init();
        EngineSoot.init();
        ReturnGauge.init();
        ClimbHomeHint.init();
    }
}
