package io.github.pkeppeler.deepcharter.client;

import io.github.pkeppeler.deepcharter.client.beam.BeamClientInit;
import io.github.pkeppeler.deepcharter.client.charter.CharterClientInit;
import io.github.pkeppeler.deepcharter.client.colony.ColonyClientInit;
import io.github.pkeppeler.deepcharter.client.continuity.ContinuityClientInit;
import io.github.pkeppeler.deepcharter.client.creature.CreatureClientInit;
import io.github.pkeppeler.deepcharter.client.fuel.FuelClientInit;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookClientInit;
import io.github.pkeppeler.deepcharter.client.hangar.HangarClientInit;
import io.github.pkeppeler.deepcharter.client.layer.LayerClientInit;
import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.client.market.MarketClientInit;
import io.github.pkeppeler.deepcharter.client.ore.OreClientInit;
import io.github.pkeppeler.deepcharter.client.outpost.OutpostClientInit;
import io.github.pkeppeler.deepcharter.client.pad.PadClientInit;
import io.github.pkeppeler.deepcharter.client.pod.PodClientInit;
import io.github.pkeppeler.deepcharter.client.records.RecordsClientInit;
import io.github.pkeppeler.deepcharter.client.repair.RepairClientInit;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerClientInit;
import io.github.pkeppeler.deepcharter.client.sound.SoundClientInit;
import io.github.pkeppeler.deepcharter.client.suit.SuitClientInit;
import io.github.pkeppeler.deepcharter.client.surface.SurfaceClientInit;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalClientInit;
import io.github.pkeppeler.deepcharter.client.texture.TextureClientInit;
import io.github.pkeppeler.deepcharter.client.theme.ThemeClientInit;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionClientInit;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeClientInit;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointClientInit;
import io.github.pkeppeler.deepcharter.client.wreck.WreckClientInit;
import net.fabricmc.api.ClientModInitializer;

public class DeepCharterClient implements ClientModInitializer {
    // One line per feature. Features register their own parts from their XClientInit.init(), so a
    // new part never edits this class.
    @Override
    public void onInitializeClient() {
        ClientDisconnect.init();
        BeamClientInit.init();
        CharterClientInit.init();
        ColonyClientInit.init();
        ContinuityClientInit.init();
        CreatureClientInit.init();
        FuelClientInit.init();
        HandbookClientInit.init();
        HangarClientInit.init();
        HudTop.init();
        LayerClientInit.init();
        MarketClientInit.init();
        OreClientInit.init();
        OutpostClientInit.init();
        PadClientInit.init();
        PodClientInit.init();
        RecordsClientInit.init();
        RepairClientInit.init();
        ScannerClientInit.init();
        SoundClientInit.init();
        SuitClientInit.init();
        SurfaceClientInit.init();
        TerminalClientInit.init();
        TextureClientInit.init();
        ThemeClientInit.init();
        TransmissionClientInit.init();
        UpgradeClientInit.init();
        WaypointClientInit.init();
        WreckClientInit.init();
    }
}
