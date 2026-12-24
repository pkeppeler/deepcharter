package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.colony.plinth.PlinthInit;
import io.github.pkeppeler.deepcharter.economy.Economy;

/**
 * Server entry point for the colony feature, called from DeepCharter. Issues: #64.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class ColonyInit {
    private ColonyInit() {}

    public static void init() {
        Economy.load(Building.class);
        ColonyRegistry.register();
        WorldFormat.init();
        WorldFormatGate.init();
        ColonyBuilder.init();
        ColonySpawns.init();
        Buildings.init();
        FuseSale.init();
        FuseFinds.init();
        TownLights.init();
        RoadTerminals.init();
        HaulRoadEvents.init();
        Conduit.init();
        FounderStatue.init();
        ColonyDisplays.init();
        ColonyPhonograph.init();
        ColonyRations.init();
        ColonyReadout.init();
        PlinthInit.init();
    }
}
