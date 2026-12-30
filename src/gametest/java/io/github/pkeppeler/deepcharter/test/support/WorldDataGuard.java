package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.ColonyDisplays;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.CrashSiteData;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.colony.HaulRoadData;
import io.github.pkeppeler.deepcharter.colony.WorldFormat;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.creature.hush.HushData;
import io.github.pkeppeler.deepcharter.creature.listener.ListenerLandings;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowData;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipesData;
import io.github.pkeppeler.deepcharter.handbook.NotesData;
import io.github.pkeppeler.deepcharter.handbook.PencilPathsData;
import io.github.pkeppeler.deepcharter.handbook.PersonalHandbookData;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.LostPods;
import io.github.pkeppeler.deepcharter.hangar.TowJobData;
import io.github.pkeppeler.deepcharter.layer.CheckpointSites;
import io.github.pkeppeler.deepcharter.layer.PendingStructures;
import io.github.pkeppeler.deepcharter.market.WorkOrderData;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits;
import io.github.pkeppeler.deepcharter.pad.PadData;
import io.github.pkeppeler.deepcharter.playlog.PlayLogData;
import io.github.pkeppeler.deepcharter.pod.PodLightLedger;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.pod.TowCables;
import io.github.pkeppeler.deepcharter.rampup.RampUpData;
import io.github.pkeppeler.deepcharter.records.RecordsData;
import io.github.pkeppeler.deepcharter.start.StartData;
import io.github.pkeppeler.deepcharter.surface.SalvageLotsData;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.waypoint.SharedWaypoints;
import io.github.pkeppeler.deepcharter.wreck.ConvoyData;
import io.github.pkeppeler.deepcharter.wreck.CrawlerData;
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrailData;
import io.github.pkeppeler.deepcharter.wreck.ShrineData;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Fails the server GameTest run when a test leaves the world's saved data swapped across a tick boundary.
 *
 * <p>GameTests in a batch interleave only between ticks. A test that swaps a world-global record
 * ({@code WorldData.with(server, TYPE, fresh, body)}) and puts the world's back in a {@code finally} on the same tick, with no wait in
 * between, is invisible to every other test. A swap that outlives its tick is seen by the tests that run in it, and makes the
 * suite depend on the order. No test needs one: a test that must change a record over many ticks sets it from a tick listener
 * that restores it in the same tick (see the poll test in {@code HandbookChaptersOneToFiveTest}).
 *
 * <p>At the start of every tick this compares each record with the one the previous tick started with. Only the dedicated GameTest
 * server is watched: the client suite's integrated server is not.
 */
public final class WorldDataGuard implements ModInitializer {
    private static final List<SavedDataType<?>> WATCHED = List.of(
            CharterData.TYPE,
            ColonySite.TYPE,
            HandbookProgressData.TYPE,
            NotesData.TYPE,
            PlacedNotesData.TYPE,
            KnownRecipesData.TYPE,
            PencilPathsData.TYPE,
            PersonalHandbookData.TYPE,
            HangarData.TYPE,
            LostPods.TYPE,
            CheckpointSites.TYPE,
            HushData.TYPE,
            ListenerLandings.TYPE,
            TowJobData.TYPE,
            WorkOrderData.TYPE,
            PodLightLedger.TYPE,
            Serials.TYPE,
            TowCables.TYPE,
            StartData.TYPE,
            TownPower.TYPE,
            BuildingPower.TYPE,
            TransmissionData.TYPE,
            ColonyDisplays.TYPE,
            OutpostData.TYPE,
            PadData.TYPE,
            OutpostVisits.TYPE,
            WorldFormat.TYPE,
            PendingStructures.TYPE,
            SharedWaypoints.TYPE,
            WreckSightings.TYPE,
            ConvoyData.TYPE,
            ShrineData.TYPE,
            CrawlerData.TYPE,
            ProspectorTrailData.TYPE,
            FindSetData.TYPE,
            SalvageLotsData.TYPE,
            RampUpData.TYPE,
            PlayLogData.TYPE,
            HaulRoadData.TYPE,
            CrashSiteData.TYPE,
            RecordsData.TYPE,
            FuseFinds.TYPE,
            UndertowData.TYPE,
            GreatListenerData.TYPE,
            LairData.TYPE);
    private static final Map<SavedDataType<?>, SavedData> SEEN = new HashMap<>();

    @Override
    public void onInitialize() {
        ServerTickEvents.START_SERVER_TICK.register(WorldDataGuard::check);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            SEEN.clear();
            WorldData.forgetSwappers();
        });
    }

    private static void check(MinecraftServer server) {
        if (!server.isDedicatedServer()) {
            return;
        }
        for (SavedDataType<?> type : WATCHED) {
            SavedData now = server.getDataStorage().computeIfAbsent(type);
            SavedData before = SEEN.put(type, now);
            if (before != null && before != now) {
                throw new IllegalStateException(
                        "The world's " + type.id() + " was swapped across a tick; last swapped by "
                                + WorldData.lastSwapper(type).orElse("a test that does not use WorldData")
                                + ". Swap through WorldData, which restores it in a finally"
                                + " on the tick that swapped it.");
            }
        }
    }
}
