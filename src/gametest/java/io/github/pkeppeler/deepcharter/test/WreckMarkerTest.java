package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectDone;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.madeSince;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.pod;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.WreckMarkerPayload;
import io.github.pkeppeler.deepcharter.hangar.WreckMarkers;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.waypoint.WaypointState;
import io.github.pkeppeler.deepcharter.waypoint.Waypoints;
import io.github.pkeppeler.deepcharter.wreck.WreckHold;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * The server's side of the wreck marker (#2262): only the owner of a wrecked Mole is told where it lies, and told again
 * when it moves or stops being something to find. Every check runs inside one tick of a swapped-in hangar record, and
 * the players' packets are read the ticks after.
 */
public class WreckMarkerTest {
    /** The ticks after which a mock has read what was sent it. */
    private static final int READ_TICKS = 3;

    @GameTest(maxTicks = MAX_TICKS)
    public void onlyTheOwnerIsToldWhereTheirWreckedMoleLies(GameTestHelper helper) {
        inTheHangar(helper, before -> {
            Crew crew = Crew.of(helper);
            List<WreckMarkerPayload.Spot> at = new ArrayList<>();
            withFreshWorld(helper, () -> {
                PodEntity mole = crew.takeMole(helper, before);
                MinecraftServer server = server(helper);
                WreckMarkers.check(server);
                // The crew's Prospector-like pod, registered to the charter but nobody's Mole, is never marked.
                pod(helper, Optional.of(crew.charter()), true);
                WreckMarkers.check(server);
                mole.damageHull(mole.maxHull());
                expect(helper, Wrecks.isWreck(mole), "the Mole is a wreck");
                WreckMarkers.check(server);
                WreckMarkers.check(server);
                at.add(spotOf(helper, mole));
            });
            helper.runAfterDelay(READ_TICKS, () -> {
                // The record swapped back holds no Mole, so the next tick takes the marker away.
                expect(
                        helper,
                        told(crew.owner()).equals(List.of(Optional.of(at.getFirst()), Optional.empty())),
                        "the owner is told once where the wreck lies, got %s",
                        told(crew.owner()));
                expect(
                        helper,
                        told(crew.crewmate()).isEmpty() && told(crew.stranger()).isEmpty(),
                        "nobody else is told: the crewmate got %s, the stranger %s",
                        told(crew.crewmate()),
                        told(crew.stranger()));
                helper.succeed();
            });
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theMarkerFollowsATowedWreckAndGoesWhenThereIsNothingToFind(GameTestHelper helper) {
        inTheHangar(helper, before -> {
            Crew crew = Crew.of(helper);
            List<Optional<WreckMarkerPayload.Spot>> expected = new ArrayList<>();
            withFreshWorld(helper, () -> {
                PodEntity mole = crew.takeMole(helper, before);
                MinecraftServer server = server(helper);
                mole.damageHull(mole.maxHull());
                WreckMarkers.check(server);
                expected.add(Optional.of(spotOf(helper, mole)));

                // Towed: the owner is told its new place.
                mole.setPos(helper.absoluteVec(new Vec3(2.5, 2, 2.5)));
                WreckMarkers.check(server);
                expected.add(Optional.of(spotOf(helper, mole)));

                // Home, in the console's reach.
                Vec3 away = mole.position();
                mole.setPos(Vec3.atBottomCenterOf(hangarAnchor(helper)));
                WreckMarkers.check(server);
                expected.add(Optional.empty());
                mole.setPos(away);
                WreckMarkers.check(server);
                expected.add(Optional.of(spotOf(helper, mole)));

                Wrecks.restore(mole, mole.maxHull());
                WreckMarkers.check(server);
                expected.add(Optional.empty());

                // Wrecked again, then the chunk unloads: the place it was last seen stands.
                mole.damageHull(mole.maxHull());
                WreckMarkers.check(server);
                expected.add(Optional.of(spotOf(helper, mole)));
                mole.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                WreckMarkers.check(server);
            });
            helper.runAfterDelay(READ_TICKS, () -> {
                List<Optional<WreckMarkerPayload.Spot>> got = told(crew.owner());
                // The last check after the unload sends nothing: the place is the one already held. The record swapped
                // back holds no Mole, so the next tick takes the marker away.
                expected.add(Optional.empty());
                expect(helper, got.equals(expected), "the owner is told %s, got %s", expected, got);
                helper.succeed();
            });
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theMarkerStaysAcrossAChangeOfCharterAndGoesWhenTheWreckIsGivenUp(GameTestHelper helper) {
        inTheHangar(helper, before -> {
            Crew crew = Crew.of(helper);
            List<Optional<WreckMarkerPayload.Spot>> expected = new ArrayList<>();
            withFreshWorld(helper, () -> {
                PodEntity mole = crew.takeMole(helper, before);
                MinecraftServer server = server(helper);
                mole.damageHull(mole.maxHull());
                WreckMarkers.check(server);
                expected.add(Optional.of(spotOf(helper, mole)));

                UUID owner = crew.owner().player().getUUID();
                expect(helper, Charters.leave(server, owner).isEmpty(), "leaving the charter");
                WreckMarkers.check(server);

                // Gone for good: scrapped, written off or destroyed.
                mole.discard();
                WreckMarkers.check(server);
                expected.add(Optional.empty());
            });
            helper.runAfterDelay(READ_TICKS, () -> {
                expect(
                        helper,
                        told(crew.owner()).equals(expected),
                        "the owner is told %s, got %s",
                        expected,
                        told(crew.owner()));
                helper.succeed();
            });
        });
    }

    /** The line of a tracked waypoint: a new wreck takes it, a tow home gives it back, and out again leaves it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aWreckTakesTheLineOnceAndGivesItBack(GameTestHelper helper) {
        inTheHangar(helper, before -> {
            Crew crew = Crew.of(helper);
            withFreshWorld(helper, () -> {
                PodEntity mole = crew.takeMole(helper, before);
                MinecraftServer server = server(helper);
                ServerPlayer owner = crew.owner().player();
                Waypoint own = new Waypoint(7, "Mine", WaypointMark.RING, new Waypoint.Spot(0, 40, 0), true);
                owner.setAttached(
                        WaypointState.TYPE,
                        Versioned.of(new WaypointState(
                                true, 8, List.of(own), Optional.of(7), Optional.empty(), Optional.empty())));
                mole.damageHull(mole.maxHull());
                WreckMarkers.check(server);
                expect(helper, Waypoints.of(owner).followed().isEmpty(), "a new wreck takes the line");
                Vec3 away = mole.position();
                mole.setPos(Vec3.atBottomCenterOf(hangarAnchor(helper)));
                WreckMarkers.check(server);
                expect(helper, Waypoints.of(owner).followed().equals(Optional.of(7)), "home, it gives the line back");
                mole.setPos(away);
                WreckMarkers.check(server);
                expect(helper, Waypoints.of(owner).followed().equals(Optional.of(7)), "towed out, it takes nothing");
                // Restored and wrecked again with no check between, as while the owner is away.
                Wrecks.restore(mole, mole.maxHull());
                mole.damageHull(mole.maxHull());
                WreckMarkers.check(server);
                expect(helper, Waypoints.of(owner).followed().isEmpty(), "wrecked again, it is a new wreck");
                WreckMarkers.toggle(server, owner);
                expect(helper, Waypoints.of(owner).followed().equals(Optional.of(7)), "hidden, it leads nowhere");
            });
            helper.succeed();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void anOwnerWhoLogsBackInIsToldAgain(GameTestHelper helper) {
        inTheHangar(helper, before -> {
            Crew crew = Crew.of(helper);
            List<WreckMarkerPayload.Spot> at = new ArrayList<>();
            List<MockPlayer> back = new ArrayList<>();
            withFreshWorld(helper, () -> {
                PodEntity mole = crew.takeMole(helper, before);
                MinecraftServer server = server(helper);
                mole.damageHull(mole.maxHull());
                WreckMarkers.check(server);
                at.add(spotOf(helper, mole));

                back.add(crew.relogOwner(helper));
                WreckMarkers.check(server);
            });
            helper.runAfterDelay(READ_TICKS, () -> {
                List<Optional<WreckMarkerPayload.Spot>> got = told(back.getFirst());
                expect(
                        helper,
                        got.equals(List.of(Optional.of(at.getFirst()), Optional.empty())),
                        "the owner who came back is told where the wreck lies, got %s",
                        got);
                helper.succeed();
            });
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theStopNotesWhereALoadedWreckLies(GameTestHelper helper) {
        inTheHangar(helper, before -> {
            Crew crew = Crew.of(helper);
            List<Optional<WreckMarkerPayload.Spot>> expected = new ArrayList<>();
            withFreshWorld(helper, () -> {
                PodEntity mole = crew.takeMole(helper, before);
                MinecraftServer server = server(helper);
                mole.damageHull(mole.maxHull());
                WreckMarkers.check(server);
                expected.add(Optional.of(spotOf(helper, mole)));

                // Towed with no check since, then the server stops and the pod is gone from memory.
                mole.setPos(helper.absoluteVec(new Vec3(2.5, 2, 2.5)));
                WreckSightings.noteLoaded(server);
                expected.add(Optional.of(spotOf(helper, mole)));
                mole.remove(Entity.RemovalReason.UNLOADED_WITH_PLAYER);
                WreckMarkers.check(server);
                expected.add(Optional.empty());
            });
            helper.runAfterDelay(READ_TICKS, () -> {
                expect(
                        helper,
                        told(crew.owner()).equals(expected),
                        "the owner is told %s, got %s",
                        expected,
                        told(crew.owner()));
                helper.succeed();
            });
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aHiddenWreckStaysHiddenOverARelogAndTheNextWreckShows(GameTestHelper helper) {
        inTheHangar(helper, before -> {
            Crew crew = Crew.of(helper);
            List<MockPlayer> back = new ArrayList<>();
            withFreshWorld(helper, () -> {
                PodEntity mole = crew.takeMole(helper, before);
                MinecraftServer server = server(helper);
                mole.damageHull(mole.maxHull());
                WreckMarkers.check(server);
                // The crewmate's switch does nothing to it: they have no wreck.
                WreckMarkers.toggle(server, crew.crewmate().player());
                WreckMarkers.toggle(server, crew.owner().player());

                back.add(crew.relogOwner(helper));
                WreckMarkers.check(server);

                Wrecks.restore(mole, mole.maxHull());
                WreckMarkers.check(server);
                mole.damageHull(mole.maxHull());
                WreckMarkers.check(server);
            });
            helper.runAfterDelay(READ_TICKS, () -> {
                // The player who left read nothing sent in the tick they left, so the choice is seen on their return.
                List<Boolean> second = shown(back.getFirst());
                expect(
                        helper,
                        second.equals(List.of(false, true)),
                        "it is still hidden after a relog and the next wreck shows, got %s",
                        second);
                expect(
                        helper,
                        told(crew.crewmate()).isEmpty() && told(crew.stranger()).isEmpty(),
                        "nobody else is told of it");
                helper.succeed();
            });
        });
    }

    /** Whether each place {@code mock} was sent is shown, oldest first. */
    private static List<Boolean> shown(MockPlayer mock) {
        return mock.payloadsOf(WreckMarkerPayload.class).stream()
                .filter(payload -> payload.spot().isPresent())
                .map(WreckMarkerPayload::shown)
                .toList();
    }

    @GameTest
    public void aSightingSavedBeforeTheSwitchLoadsShown(GameTestHelper helper) {
        CompoundTag sighting = new CompoundTag();
        sighting.put(
                "pod",
                UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, UUID.randomUUID()).getOrThrow());
        sighting.putString("level", "minecraft:overworld");
        sighting.put(
                "pos",
                BlockPos.CODEC.encodeStart(NbtOps.INSTANCE, BlockPos.ZERO).getOrThrow());
        sighting.putBoolean("lore", false);
        ListTag list = new ListTag();
        list.add(sighting);
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", 1);
        saved.put("sightings", list);

        CompoundTag again = (CompoundTag) WreckSightings.CODEC
                .encodeStart(
                        NbtOps.INSTANCE,
                        WreckSightings.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow())
                .getOrThrow();
        expect(
                helper,
                again.getIntOr("version", 0) == WreckSightings.VERSION
                        && again.getListOrEmpty("sightings").size() == 1
                        && !again.getListOrEmpty("sightings")
                                .getCompoundOrEmpty(0)
                                .getBooleanOr("hidden", false),
                "a version 1 sighting loads and saves as shown, got %s",
                again);
        // A hidden wreck saves as hidden, so a restart does not show it again.
        CompoundTag hidden = again.copy();
        hidden.getListOrEmpty("sightings").getCompoundOrEmpty(0).putBoolean("hidden", true);
        CompoundTag kept = (CompoundTag) WreckSightings.CODEC
                .encodeStart(
                        NbtOps.INSTANCE,
                        WreckSightings.CODEC.parse(NbtOps.INSTANCE, hidden).getOrThrow())
                .getOrThrow();
        expect(
                helper,
                kept.getListOrEmpty("sightings").getCompoundOrEmpty(0).getBooleanOr("hidden", false),
                "a hidden sighting stays hidden through a save, got %s",
                kept);
        helper.succeed();
    }

    /** Version 2 is what a world has from before a wreck had an id of its own. */
    @GameTest
    public void aHiddenSightingOfVersionTwoStaysHiddenAndHasItsPodsId(GameTestHelper helper) {
        UUID pod = UUID.fromString("00000000-0000-0001-0000-000000000002");
        CompoundTag saved = snbt("""
                {version: 2, sightings: [{pod: [I; 0, 1, 0, 2], level: "minecraft:overworld", pos: [I; 5, -40, 7],
                lore: 0b, hidden: 1b}]}""");
        CompoundTag again = (CompoundTag) WreckSightings.CODEC
                .encodeStart(
                        NbtOps.INSTANCE,
                        WreckSightings.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow())
                .getOrThrow();
        CompoundTag sighting = again.getListOrEmpty("sightings").getCompoundOrEmpty(0);
        expect(
                helper,
                again.getIntOr("version", 0) == WreckSightings.VERSION
                        && sighting.getBooleanOr("hidden", false)
                        && sighting.read("pod", UUIDUtil.CODEC).equals(Optional.of(pod))
                        && sighting.read("wreck", UUIDUtil.CODEC).equals(Optional.of(pod)),
                "a version 2 sighting stays hidden and its wreck has its pod's id, got %s",
                again);
        helper.succeed();
    }

    /** The panel shows so many kinds: a longer saved list is cut to them. */
    @GameTest
    public void aSavedHoldWithMoreKindsThanThePanelShowsIsCut(GameTestHelper helper) {
        CompoundTag saved = snbt("""
                {version: 4, sightings: [{pod: [I; 0, 1, 0, 2], level: "minecraft:overworld", pos: [I; 5, -40, 7],
                lore: 0b, hold: {known: 1b, more: 0, best: [{item: "minecraft:stone", count: 3},
                {item: "minecraft:dirt", count: 2}, {item: "minecraft:sand", count: 1}]}}]}""");
        CompoundTag again = (CompoundTag) WreckSightings.CODEC
                .encodeStart(
                        NbtOps.INSTANCE,
                        WreckSightings.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow())
                .getOrThrow();
        int kinds = again.getListOrEmpty("sightings")
                .getCompoundOrEmpty(0)
                .getCompoundOrEmpty("hold")
                .getListOrEmpty("best")
                .size();
        expect(helper, kinds == WreckHold.SHOWN, "the saved hold is cut to %s kinds, got %s", WreckHold.SHOWN, again);
        helper.succeed();
    }

    /** Without its id a wreck would be a new one after a restart, and take the line from a waypoint again. */
    @GameTest
    public void aWrecksOwnIdSurvivesASave(GameTestHelper helper) {
        CompoundTag saved = snbt("""
                {version: 3, sightings: [{pod: [I; 0, 1, 0, 2], level: "minecraft:overworld", pos: [I; 5, -40, 7],
                lore: 0b, hidden: 0b, wreck: [I; 0, 3, 0, 4]}]}""");
        CompoundTag again = (CompoundTag) WreckSightings.CODEC
                .encodeStart(
                        NbtOps.INSTANCE,
                        WreckSightings.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow())
                .getOrThrow();
        expect(
                helper,
                again.getIntOr("version", 0) == WreckSightings.VERSION
                        && !again.getListOrEmpty("sightings")
                                .getCompoundOrEmpty(0)
                                .contains("hold"),
                "a version 3 sighting is written as the current version, its hold unknown, got %s",
                again);
        Optional<UUID> wreck =
                again.getListOrEmpty("sightings").getCompoundOrEmpty(0).read("wreck", UUIDUtil.CODEC);
        expect(
                helper,
                wreck.equals(Optional.of(UUID.fromString("00000000-0000-0003-0000-000000000004"))),
                "the wreck keeps its own id, not its pod's, got %s",
                again);
        helper.succeed();
    }

    private static CompoundTag snbt(String text) {
        try {
            return TagParser.parseCompoundFully(text);
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException(text, e);
        }
    }

    private static WreckMarkerPayload.Spot spotOf(GameTestHelper helper, PodEntity pod) {
        BlockPos pos = pod.blockPosition();
        return new WreckMarkerPayload.Spot(pos.getX(), Depth.of(helper.getLevel(), pos.getY()), pos.getZ());
    }

    private static List<Optional<WreckMarkerPayload.Spot>> told(MockPlayer mock) {
        return mock.payloadsOf(WreckMarkerPayload.class).stream()
                .map(WreckMarkerPayload::spot)
                .toList();
    }

    /** An owner, a member of the same charter, and a player of another, all with the channel announced. */
    private record Crew(
            MockPlayer owner, MockPlayer crewmate, MockPlayer stranger, CharterId charter, BlockPos consoleAt) {
        static Crew of(GameTestHelper helper) {
            MockPlayer owner = member(helper, "Owner");
            MockPlayer crewmate = MockPlayers.join(helper, "Crewmate");
            crewmate.player().setGameMode(GameType.SURVIVAL);
            MockPlayer stranger = member(helper, "Stranger");
            CharterId charter = charterOf(helper, owner).id();
            MinecraftServer server = server(helper);
            expect(
                    helper,
                    Charters.apply(server, crewmate.player().getUUID(), charter).isEmpty()
                            && Charters.approve(
                                            server,
                                            owner.player().getUUID(),
                                            crewmate.player().getUUID())
                                    .isEmpty(),
                    "the crewmate joins the owner's charter");
            BlockPos console = console(helper, owner);
            stand(helper, crewmate, console);
            stand(helper, stranger, console);
            List.of(owner, crewmate, stranger).forEach(mock -> mock.announceChannel(WreckMarkerPayload.TYPE));
            return new Crew(owner, crewmate, stranger, charter, console);
        }

        /** The owner leaves and joins again, standing at the console with the channel announced. */
        MockPlayer relogOwner(GameTestHelper helper) {
            UUID id = owner.player().getUUID();
            owner.leave();
            MockPlayer again = MockPlayers.join(helper, "Owner", id);
            stand(helper, again, consoleAt);
            again.announceChannel(WreckMarkerPayload.TYPE);
            return again;
        }

        /** Takes the owner's Mole at the console and brings it to the test's floor, out of the console's reach. */
        PodEntity takeMole(GameTestHelper helper, Set<UUID> before) {
            foundTheHangar(helper);
            expectDone(helper, act(owner.player(), consoleAt, HangarTerminal.TAKE_MOLE), "taking the Mole");
            PodEntity mole = madeSince(helper, before).getLast();
            mole.setPos(helper.absoluteVec(new Vec3(5.5, 2, 5.5)));
            return mole;
        }
    }
}
