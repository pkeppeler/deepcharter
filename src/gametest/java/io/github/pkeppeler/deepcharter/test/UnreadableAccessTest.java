package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD_SPRINT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterSyncPayload;
import io.github.pkeppeler.deepcharter.charter.CharterView;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.ColonyDisplays;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.fuel.ReserveTank;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookReadPayload;
import io.github.pkeppeler.deepcharter.handbook.HandbookRegistry;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.market.WorkOrderData;
import io.github.pkeppeler.deepcharter.market.WorkOrders;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLightLedger;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSprint;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestAttachments;
import io.github.pkeppeler.deepcharter.test.support.TestAttachments.Example;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.WreckRegistry;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * The safe accessor {@link Versioned#readable}, and the attachment-backed features' tick, join and callback paths against
 * unreadable data. The SavedData-backed features (charters, handbook progress, notes, colony, work orders, serials,
 * town power, transmissions, hangar, pod lights) and pod cargo have their own tests, listed in the PR. Serials are read
 * by explicit purchases only, and their refusals run the real paths: {@code
 * UpgradeTerminalTest.unreadableSerialsRefuseBeforeTheSpend} (the upgrade buy), {@code FoundingMoleHangarTest} (the
 * hangar buy) and {@code ProspectorChassisTest} (the hangar restore).
 */
public class UnreadableAccessTest {
    private static final Identifier ENTRY = Identifier.fromNamespaceAndPath("deepcharter_test", "an_entry");

    @GameTest
    public void readableGivesTheValueOrNothingAndLogsOncePerOwner(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        PodEntity other = helper.spawn(PodRegistry.POD, 4, 2, 2);
        try {
            if (!Optional.of(Example.DEFAULT).equals(Versioned.readable(pod, TestAttachments.EXAMPLE))) {
                throw failure(helper, "an unset attachment reads as its initial value");
            }
            if (pod.getAttached(TestAttachments.EXAMPLE) != null) {
                throw failure(helper, "reading must not create the attachment");
            }
            pod.setAttached(TestAttachments.EXAMPLE, Versioned.of(new Example(3)));
            if (!Optional.of(new Example(3)).equals(Versioned.readable(pod, TestAttachments.EXAMPLE))) {
                throw failure(helper, "a readable attachment reads as its value");
            }

            UnreadableChecks.makeUnreadable(pod, TestAttachments.EXAMPLE);
            UnreadableChecks.makeUnreadable(other, TestAttachments.EXAMPLE);
            LogCapture first = LogCapture.start(pod.getUUID().toString());
            LogCapture second = LogCapture.start(other.getUUID().toString());
            for (int i = 0; i < 5; i++) {
                if (Versioned.readable(pod, TestAttachments.EXAMPLE).isPresent()) {
                    throw failure(helper, "an unreadable attachment reads as nothing");
                }
            }
            Versioned.readable(other, TestAttachments.EXAMPLE);
            if (first.errors().size() != 1 || second.errors().size() != 1) {
                throw failure(helper, "each owner is logged once, got %s and %s", first.errors(), second.errors());
            }
            if (!first.errors()
                            .getFirst()
                            .contains(TestAttachments.EXAMPLE.identifier().toString())
                    || !first.errors().getFirst().contains(String.valueOf(UnreadableChecks.FUTURE_VERSION))) {
                throw failure(helper, "the log names the attachment and the saved version: %s", first.errors());
            }
            helper.succeed();
        } finally {
            pod.discard();
            other.discard();
        }
    }

    @GameTest
    public void everyPodAttachmentUnreadableNeverThrowsFromATickAMountOrAHullBreak(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        MockPlayer mock = MockPlayers.join(helper, "unreadable-pod-paths");
        try {
            UnreadableChecks.makeUnreadable(pod, PodComponents.STATE);
            UnreadableChecks.makeUnreadable(pod, PodTowing.STATE);
            UnreadableChecks.makeUnreadable(pod, WreckRegistry.STATE);
            UnreadableChecks.makeUnreadable(pod, ReserveTank.STATE);
            UnreadableChecks.makeUnreadable(pod, EngineSoot.STATE);
            UnreadableChecks.makeUnreadable(pod, PodSprint.STATE);
            Map<String, Runnable> paths = new LinkedHashMap<>();
            paths.put("stats", () -> PodStats.of(pod));
            paths.put("components", () -> {
                PodComponents.registration(pod);
                PodComponents.partOf(pod, ComponentTrack.HULL);
                PodComponents.effectiveTier(pod, ComponentTrack.RADIATOR);
                PodComponents.radiatorRatio(pod);
                PodComponents.ownerCharter(pod);
                PodComponents.mayAccess(pod, Optional.empty());
            });
            paths.put("mount", () -> PodEvents.canMount(pod, mock.player()));
            paths.put("towing", () -> {
                PodTowing.towerId(pod);
                PodTowing.isTowed(pod);
                PodTowing.refusal(pod, pod);
            });
            paths.put("wreck", () -> Wrecks.isWreck(pod));
            paths.put("reserve tank", () -> ReserveTank.isInstalled(pod));
            paths.put("engine soot", () -> {
                EngineSoot.soot(pod);
                EngineSoot.burnMultiplier(pod);
                EngineSoot.output(EngineSoot.soot(pod));
                EngineSoot.launchRefused(pod);
                EngineSoot.refuelled(pod, 1f, 1f, Identifier.withDefaultNamespace("charcoal"));
                EngineSoot.burned(pod, 1f);
                EngineSoot.flush(pod);
            });
            paths.put("tick with fuel in the tank", () -> {
                pod.setFuel(60f);
                for (int i = 0; i < 20; i++) {
                    pod.tick();
                }
            });
            paths.put("hull break", () -> pod.setHull(0f));
            UnreadableChecks.assertNoThrow(helper, "pod attachments", paths);
            helper.succeed();
        } finally {
            mock.leave();
            pod.discard();
        }
    }

    /** A pilot sprinting with W in a pod whose sprint state is unreadable: no throw, no boost, nothing written. */
    @GameTest
    public void anUnreadableSprintStateNeverThrowsFromASprintingPilotAndIsKept(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        MockPlayer mock = MockPlayers.join(helper, "unreadable-sprint");
        try {
            UnreadableChecks.makeUnreadable(pod, PodSprint.STATE);
            if (!mock.player().startRiding(pod)) {
                throw failure(helper, "the pilot could not mount the pod");
            }
            mock.setInput(FORWARD_SPRINT);
            Map<String, Runnable> paths = new LinkedHashMap<>();
            paths.put("ticks with sprint and W held", () -> {
                pod.setFuel(60f);
                for (int i = 0; i < 5; i++) {
                    pod.tick();
                }
            });
            paths.put("stats", () -> PodStats.of(pod));
            paths.put("boosting", () -> PodSprint.boosting(pod));
            paths.put("hull break", () -> pod.setHull(0f));
            UnreadableChecks.assertNoThrow(helper, "pod sprint", paths);
            if (PodSprint.boosting(pod)) {
                throw failure(helper, "an unreadable sprint state reads as a boost");
            }
            if (!(pod.getAttached(PodSprint.STATE) instanceof Versioned.Unreadable<?>)) {
                throw failure(
                        helper, "the sprint wrote over its unreadable state: %s", pod.getAttached(PodSprint.STATE));
            }
            helper.succeed();
        } finally {
            mock.leave();
            pod.discard();
        }
    }

    @GameTest
    public void unreadablePodLoreReadsAsNotTheFamousProspectorAndNeverThrows(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.PROSPECTOR, 2, 2, 2);
        try {
            PodComponents.markLore(pod, Serials.FAMOUS_PROSPECTOR);
            UnreadableChecks.makeUnreadable(pod, PodComponents.LORE);
            UnreadableChecks.assertNoThrow(
                    helper, "pod lore", Map.of("famous prospector", () -> PodComponents.isFamousProspector(pod)));
            if (PodComponents.isFamousProspector(pod)) {
                throw failure(helper, "unreadable lore should read as not the famous Prospector");
            }
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    @GameTest
    public void unreadableReadMarksNeverThrowFromAJoinOrAReadRequest(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = MockPlayers.join(helper, "unreadable-read-marks");
        ServerPlayer player = mock.player();
        try {
            UnreadableChecks.makeUnreadable(player, HandbookRegistry.READ_MARKS);
            LogCapture logged = LogCapture.start(player.getUUID().toString());
            Map<String, Runnable> paths = new LinkedHashMap<>();
            paths.put("is read", () -> {
                if (ReadMarks.isRead(player, ENTRY)) {
                    throw new IllegalStateException("unreadable marks show nothing as read");
                }
            });
            paths.put("read request", () -> {
                HandbookReadPayload.handle(server, player, ENTRY);
                if (ReadMarks.isRead(player, ENTRY)) {
                    throw new IllegalStateException("a read request marks nothing when the marks are unreadable");
                }
            });
            UnreadableChecks.assertNoThrow(helper, "read marks", paths);
            if (logged.errors().size() != 1) {
                throw failure(helper, "the unreadable marks are logged once, got %s", logged.errors());
            }
            helper.succeed();
        } finally {
            mock.leave();
        }
    }

    /** Unreadable charters: every feature that looks a player's or a pod's charter up on a tick, a join or a callback skips. */
    @GameTest
    public void unreadableChartersNeverThrowFromATickAJoinOrACallback(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = helper.getLevel();
        MockPlayer mock = MockPlayers.join(helper, "unreadable-charters");
        ServerPlayer player = mock.player();
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        CharterId charter = CharterId.random();
        PodComponents.register(pod, charter);
        AtomicInteger joins = new AtomicInteger();
        try {
            Map<String, Runnable> paths = new LinkedHashMap<>();
            paths.put("charter sync", () -> CharterSyncPayload.send(server, player));
            paths.put("handbook poll", () -> HandbookProgress.sweep(player));
            paths.put("transmission zone poll", () -> TransmissionTriggers.pollZones(server));
            paths.put("transmission login", () -> Transmissions.deliverOnLogin(server, player));
            paths.put(
                    "transmission fire",
                    () -> Transmissions.fire(
                            server,
                            TransmissionData.get(server),
                            charter,
                            TransmissionCatalog.all().getFirst().id()));
            paths.put(
                    "transmission fire for the running server",
                    () -> Transmissions.fire(
                            charter, TransmissionCatalog.all().getFirst().id()));
            paths.put(
                    "transmission replay", () -> Transmissions.replayTo(server, TransmissionData.get(server), charter));
            paths.put(
                    "transmission deliver", () -> Transmissions.deliver(server, TransmissionData.get(server), charter));
            paths.put("readable charter forms", () -> {
                if (Charters.readableCharterOf(server, player.getUUID()).isPresent()
                        || Charters.readableFind(server, charter).isPresent()) {
                    throw new IllegalStateException("unreadable charters read as nothing");
                }
            });
            paths.put("breach crossing", () -> TransmissionTriggers.onCrossed(player, level, level, 1, 2));
            paths.put("pod ownership", () -> {
                PodComponents.ownerCharter(pod);
                PodComponents.mayAccess(pod, Optional.empty());
                PodEvents.canMount(pod, player);
            });
            paths.put(
                    "join and leave",
                    () -> MockPlayers.join(
                                    server,
                                    "unreadable-charters-" + joins.incrementAndGet(),
                                    helper.getLevel(),
                                    helper.absoluteVec(Vec3.ZERO))
                            .leave());
            UnreadableChecks.assertSavedDataNoThrow(helper, "charters", server, CharterData.TYPE, paths);
            helper.succeed();
        } finally {
            mock.leave();
            pod.discard();
        }
    }

    /** The join sync's payload: the player's view when charters are readable, nothing (and no throw) when they are not. */
    @GameTest
    public void theCharterSyncPayloadIsEmptyWhenChartersAreUnreadableAndTheViewWhenReadable(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = MockPlayers.join(helper, "unreadable-sync-payload");
        UUID id = mock.player().getUUID();
        try {
            Optional<CharterSyncPayload> none = CharterSyncPayload.payloadFor(server, id);
            if (none.isEmpty() || none.get().charter().isPresent()) {
                throw failure(helper, "a player on no charter is sent the no-charter view, got %s", none);
            }
            if (Charters.found(server, id, "Sync " + id.toString().substring(0, 8))
                    .isPresent()) {
                throw failure(helper, "founding should succeed");
            }
            Charter charter = Charters.charterOfOrThrow(server, id).orElseThrow();
            Optional<CharterSyncPayload> on = CharterSyncPayload.payloadFor(server, id);
            if (!on.equals(Optional.of(new CharterSyncPayload(Optional.of(CharterView.of(charter, id)))))) {
                throw failure(helper, "a player on a charter is sent that charter's view, got %s", on);
            }
            Map<String, Runnable> paths = new LinkedHashMap<>();
            paths.put("payload", () -> {
                if (CharterSyncPayload.payloadFor(server, id).isPresent()) {
                    throw new IllegalStateException("unreadable charters send nothing");
                }
            });
            UnreadableChecks.assertSavedDataNoThrow(helper, "charter sync payload", server, CharterData.TYPE, paths);
            helper.succeed();
        } finally {
            Charters.leave(server, id);
            mock.leave();
        }
    }

    @GameTest
    public void unreadableWorkOrdersNeverThrowFromAViewOrACheck(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = MockPlayers.join(helper, "unreadable-work-orders");
        try {
            Map<String, Runnable> paths = new LinkedHashMap<>();
            paths.put("view", () -> {
                if (WorkOrders.view(server, mock.player(), Optional.empty(), BlockPos.ZERO)
                        .readable()) {
                    throw new IllegalStateException("unreadable work orders show no orders");
                }
            });
            UnreadableChecks.assertSavedDataNoThrow(helper, "work orders", server, WorkOrderData.TYPE, paths);
            helper.succeed();
        } finally {
            mock.leave();
        }
    }

    @GameTest
    public void unreadableHangarNeverThrowsFromACallback(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put("derelict lookup", () -> HangarPods.derelict(server));
        paths.put("pod registration and load", () -> {
            PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
            try {
                PodComponents.register(pod, CharterId.random());
                ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(pod, helper.getLevel());
            } finally {
                pod.discard();
            }
        });
        paths.put("readable data", () -> {
            if (HangarData.readable(server).isPresent()) {
                throw new IllegalStateException("unreadable hangar data is skipped");
            }
        });
        UnreadableChecks.assertSavedDataNoThrow(helper, "hangar", server, HangarData.TYPE, paths);
        helper.succeed();
    }

    /** A colony display loading, and the Host being given his hands, against unreadable build numbers. */
    @GameTest
    public void unreadableColonyDisplaysNeverThrowFromALoadOrAWorkOrder(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        // Made and never added to the level: the load listener only reads it.
        Entity display = TestEntities.create(
                BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("block_display")),
                helper.getLevel());
        display.addTag("deepcharter_colony_build_0");
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put("display load", () -> ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(display, helper.getLevel()));
        UnreadableChecks.assertSavedDataNoThrow(helper, "colony displays", server, ColonyDisplays.TYPE, paths);
        if (display.isRemoved()) {
            throw failure(helper, "a display must be left alone while the build numbers cannot be read");
        }
        helper.succeed();
    }

    /** A lit pod ticking, and its light being released, against an unreadable ledger. */
    @GameTest
    public void anUnreadableLightLedgerNeverThrowsFromAPodTick(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        CharterId charter = CharterId.random();
        PodComponents.register(pod, charter);
        PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.LIGHTS, 2, charter));
        try {
            Map<String, Runnable> paths = new LinkedHashMap<>();
            paths.put("pod tick", () -> PodEvents.AFTER_TICK.invoker().afterTick(pod));
            paths.put("sweep", () -> ServerTickEvents.END_LEVEL_TICK.invoker().onEndTick(helper.getLevel()));
            UnreadableChecks.assertSavedDataNoThrow(helper, "pod lights", server, PodLightLedger.TYPE, paths);
            helper.succeed();
        } finally {
            pod.discard();
        }
    }
}
