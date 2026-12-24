package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.economy.Economy;

/**
 * Server entry point for the ore feature, called from DeepCharter. Issues: #56, #63.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class OreInit {
    private OreInit() {}

    public static void init() {
        Economy.load(OreType.class, FindKind.class);
        OreRegistry.register();
        OreEncumbrance.init();
        GasHazard.init();
        OreReadouts.init();
    }
}
