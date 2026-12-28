package io.github.pkeppeler.deepcharter;

import io.github.pkeppeler.deepcharter.charter.CharterInit;
import io.github.pkeppeler.deepcharter.colony.ColonyInit;
import io.github.pkeppeler.deepcharter.continuity.ContinuityInit;
import io.github.pkeppeler.deepcharter.creature.CreatureInit;
import io.github.pkeppeler.deepcharter.economy.EconomyInit;
import io.github.pkeppeler.deepcharter.fuel.FuelInit;
import io.github.pkeppeler.deepcharter.handbook.HandbookInit;
import io.github.pkeppeler.deepcharter.hangar.HangarInit;
import io.github.pkeppeler.deepcharter.layer.LayerInit;
import io.github.pkeppeler.deepcharter.market.MarketInit;
import io.github.pkeppeler.deepcharter.ore.OreInit;
import io.github.pkeppeler.deepcharter.outpost.OutpostInit;
import io.github.pkeppeler.deepcharter.pad.PadInit;
import io.github.pkeppeler.deepcharter.playlog.PlayLogInit;
import io.github.pkeppeler.deepcharter.pod.PodInit;
import io.github.pkeppeler.deepcharter.rampup.RampUpInit;
import io.github.pkeppeler.deepcharter.records.RecordsInit;
import io.github.pkeppeler.deepcharter.repair.RepairInit;
import io.github.pkeppeler.deepcharter.retired.RetiredInit;
import io.github.pkeppeler.deepcharter.scanner.ScannerInit;
import io.github.pkeppeler.deepcharter.sound.SoundInit;
import io.github.pkeppeler.deepcharter.start.StartInit;
import io.github.pkeppeler.deepcharter.suit.SuitInit;
import io.github.pkeppeler.deepcharter.surface.SurfaceInit;
import io.github.pkeppeler.deepcharter.terminal.TerminalInit;
import io.github.pkeppeler.deepcharter.transmission.TransmissionInit;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeInit;
import io.github.pkeppeler.deepcharter.waypoint.WaypointInit;
import io.github.pkeppeler.deepcharter.wreck.WreckInit;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DeepCharter implements ModInitializer {
    /** THROWAWAY for the CI timing of #2698: an ABI change, so every source set compiles. Removed after the run. */
    public static final int TIMING_THROWAWAY = 2698;

    public static final String MOD_ID = "deepcharter";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    // One line per feature. Features register their own parts from their XInit.init(), so a new
    // part never edits this class. The economy closes after the last.
    @Override
    public void onInitialize() {
        CharterInit.init();
        ColonyInit.init();
        ContinuityInit.init();
        CreatureInit.init();
        FuelInit.init();
        HandbookInit.init();
        HangarInit.init();
        LayerInit.init();
        MarketInit.init();
        OreInit.init();
        OutpostInit.init();
        PadInit.init();
        PlayLogInit.init();
        PodInit.init();
        RampUpInit.init();
        RecordsInit.init();
        RepairInit.init();
        RetiredInit.init();
        ScannerInit.init();
        SoundInit.init();
        StartInit.init();
        SuitInit.init();
        SurfaceInit.init();
        TerminalInit.init();
        TransmissionInit.init();
        UpgradeInit.init();
        WaypointInit.init();
        WreckInit.init();
        EconomyInit.init();
        LOGGER.info("Deep Charter initialised");
    }
}
