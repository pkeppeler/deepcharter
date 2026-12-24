package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.waypoint.CrewWaypointsPayload;
import io.github.pkeppeler.deepcharter.waypoint.SharedWaypoints;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Add;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Change;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Keep;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Remove;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Share;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Show;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.ShowCrews;
import io.github.pkeppeler.deepcharter.waypoint.WaypointState;
import io.github.pkeppeler.deepcharter.waypoint.Waypoints;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;

/**
 * The server's side of sharing waypoints with the crew (#2290, ADR 0237): private until its owner shares it, seen only
 * with the crew map, and gone from the crew with who leaves it.
 */
public class CrewWaypointTest {
    private static final Waypoint.Spot SPOT = new Waypoint.Spot(12, 40, -7);

    private static final CrewWaypointsPayload NOTHING = new CrewWaypointsPayload(List.of(), List.of());

    /** A player who may place waypoints, with a mock client that is told of the shared ones. */
    private static MockPlayer opened(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.announceChannel(CrewWaypointsPayload.TYPE);
        mock.player()
                .setAttached(
                        WaypointState.TYPE,
                        Versioned.of(new WaypointState(
                                true, 1, List.of(), Optional.empty(), Optional.empty(), Optional.empty())));
        return mock;
    }

    private static CrewWaypointsPayload told(MockPlayer mock) {
        List<CrewWaypointsPayload> sent = mock.payloadsOf(CrewWaypointsPayload.class);
        return sent.isEmpty() ? NOTHING : sent.getLast();
    }

    private static List<String> crews(MockPlayer mock) {
        return told(mock).crew().stream()
                .map(shared -> shared.waypoint().name() + " by " + shared.owner()
                        + (shared.waypoint().shown() ? "" : ", hidden"))
                .toList();
    }

    private static void expectCrews(GameTestHelper helper, MockPlayer mock, List<String> expected, String what) {
        expect(helper, crews(mock).equals(expected), "%s: expected %s, got %s", what, expected, crews(mock));
    }

    /**
     * In play: a waypoint is private until it is shared, only a pilot with the crew map is sent it, on foot after that
     * too, it follows its owner's changes, and it is gone when its owner leaves the charter.
     */
    @GameTest(maxTicks = 600)
    public void aSharedOneIsSeenWithTheCrewMapAlone(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer owner = opened(helper, "share-owner");
        MockPlayer pilot = opened(helper, "share-pilot");
        MockPlayer rival = opened(helper, "share-rival");
        CharterId charter = TestCharters.found(helper, server, owner.player());
        TestCharters.join(helper, server, charter, owner.player(), pilot.player());
        ScannerPods.boardWithMap(helper, pilot.player(), true);
        ScannerPods.boardWithMap(helper, rival.player(), true);
        Waypoints.handle(owner.player(), new Add("Secret", WaypointMark.RING, SPOT));
        Waypoints.handle(owner.player(), new Add("Gold", WaypointMark.PLUS, SPOT));
        Waypoints.handle(owner.player(), new Share(2, true));
        Waypoints.handle(owner.player(), new Share(2, true));
        helper.startSequence()
                .thenWaitUntil(() -> expectCrews(helper, pilot, List.of("Gold by share-owner"), "the shared one, once"))
                .thenExecute(() -> {
                    expect(helper, told(owner).mine().equals(List.of(2)), "the owner is told which they share");
                    expect(helper, told(rival).equals(NOTHING), "another charter is told nothing: %s", told(rival));
                    // Hidden from its owner, it is still the crew's, under its new name.
                    Waypoints.handle(owner.player(), new Show(2, false));
                    Waypoints.handle(owner.player(), new Change(2, "Silver", WaypointMark.BARS));
                    pilot.player().stopRiding();
                })
                .thenWaitUntil(() -> expectCrews(helper, pilot, List.of("Silver by share-owner"), "on foot, renamed"))
                .thenExecute(() -> ScannerPods.boardWithMap(helper, pilot.player(), false))
                .thenWaitUntil(() -> expectCrews(helper, pilot, List.of(), "in a pod without the part"))
                .thenExecute(() -> ScannerPods.boardWithMap(helper, pilot.player(), true))
                .thenWaitUntil(
                        () -> expectCrews(helper, pilot, List.of("Silver by share-owner"), "back in one with it"))
                .thenExecute(owner::leave)
                .thenIdle(25)
                .thenExecute(() -> {
                    expectCrews(helper, pilot, List.of("Silver by share-owner"), "with its owner offline");
                    expect(
                            helper,
                            Charters.leave(server, owner.player().getUUID()).isEmpty(),
                            "the owner leaves the charter");
                })
                .thenWaitUntil(() -> expectCrews(helper, pilot, List.of(), "once its owner has left"))
                .thenSucceed();
    }

    /** A crewmate hides one for themselves alone, or keeps a copy, which is theirs to follow and stays when it goes. */
    @GameTest(maxTicks = 400)
    public void aMateHidesOrKeepsOne(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer owner = opened(helper, "keep-owner");
        MockPlayer pilot = opened(helper, "keep-pilot");
        MockPlayer third = opened(helper, "keep-third");
        CharterId charter = TestCharters.found(helper, server, owner.player());
        TestCharters.join(helper, server, charter, owner.player(), pilot.player());
        TestCharters.join(helper, server, charter, owner.player(), third.player());
        ScannerPods.boardWithMap(helper, pilot.player(), true);
        ScannerPods.boardWithMap(helper, third.player(), true);
        Waypoints.handle(owner.player(), new Add("Gold", WaypointMark.PLUS, SPOT));
        Waypoints.handle(owner.player(), new Share(1, true));
        int[] number = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> expectCrews(helper, pilot, List.of("Gold by keep-owner"), "shared"))
                .thenExecute(() -> {
                    number[0] = told(pilot).crew().getFirst().waypoint().id();
                    Waypoints.handle(pilot.player(), new ShowCrews(number[0], false));
                })
                .thenWaitUntil(() -> expectCrews(helper, pilot, List.of("Gold by keep-owner, hidden"), "hidden"))
                .thenExecute(() -> {
                    expectCrews(helper, third, List.of("Gold by keep-owner"), "for the pilot alone");
                    Waypoints.handle(pilot.player(), new ShowCrews(number[0], true));
                    Waypoints.handle(pilot.player(), new Keep(number[0]));
                    // Shown again and pressed again, it makes no second copy.
                    Waypoints.handle(pilot.player(), new ShowCrews(number[0], true));
                    Waypoints.handle(pilot.player(), new Keep(number[0]));
                    List<Waypoint> own = Waypoints.of(pilot.player()).waypoints();
                    expect(
                            helper,
                            own.equals(List.of(new Waypoint(1, "Gold", WaypointMark.PLUS, SPOT, true))),
                            "a copy of their own, got %s",
                            own);
                    Waypoints.handle(owner.player(), new Remove(1));
                })
                .thenWaitUntil(() -> expectCrews(helper, pilot, List.of(), "removed by its owner"))
                .thenExecute(() ->
                        expect(helper, Waypoints.of(pilot.player()).waypoints().size() == 1, "the copy is the pilot's"))
                .thenSucceed();
    }

    /** The owner takes it back; a player on no charter, or without the crew map, reaches none. */
    @GameTest
    public void nobodyReachesWhatIsNotTheirs(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer owner = opened(helper, "reach-owner");
        MockPlayer mate = opened(helper, "reach-mate");
        MockPlayer loner = opened(helper, "reach-loner");
        CharterId charter = TestCharters.found(helper, server, owner.player());
        TestCharters.join(helper, server, charter, owner.player(), mate.player());
        for (MockPlayer mock : List.of(owner, mate, loner)) {
            Waypoints.handle(mock.player(), new Add("Mine", WaypointMark.PLUS, SPOT));
            Waypoints.handle(mock.player(), new Share(1, true));
        }
        Waypoints.handle(mate.player(), new Keep(1));
        Waypoints.handle(loner.player(), new Keep(1));
        for (MockPlayer mock : List.of(mate, loner)) {
            int own = Waypoints.of(mock.player()).waypoints().size();
            expect(helper, own == 1, "no copy without the crew map, got %s", own);
        }
        // By id the mate's own, which is not the owner's of the same id.
        Waypoints.handle(mate.player(), new Share(1, false));
        CompoundTag saved = saved(server);
        expect(
                helper,
                count(saved, charter) == 1,
                "the owner's stays shared when the mate takes theirs back, got %s",
                saved);
        helper.succeed();
    }

    private static CompoundTag saved(MinecraftServer server) {
        return (CompoundTag) SharedWaypoints.TYPE
                .codec()
                .encodeStart(NbtOps.INSTANCE, server.getDataStorage().computeIfAbsent(SharedWaypoints.TYPE))
                .getOrThrow();
    }

    private static int count(CompoundTag saved, CharterId charter) {
        Tag id = CharterId.CODEC.encodeStart(NbtOps.INSTANCE, charter).getOrThrow();
        return saved.getListOrEmpty("crews")
                .compoundStream()
                .filter(crew -> id.equals(crew.get("charter")))
                .mapToInt(crew -> crew.getListOrEmpty("shared").size())
                .sum();
    }

    /** The saved form, literal, as a world saved by this version has it; and what five players can fill it with. */
    @GameTest
    public void theSavedFormLoadsAndStaysSmall(GameTestHelper helper) throws IOException {
        CompoundTag shared = new CompoundTag();
        shared.putInt("number", 3);
        shared.put(
                "owner",
                UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, new UUID(1, 2)).getOrThrow());
        CompoundTag waypoint = new CompoundTag();
        waypoint.putInt("id", 8);
        waypoint.putString("name", "W".repeat(Waypoint.MAX_NAME));
        waypoint.putString("mark", "hourglass");
        CompoundTag spot = new CompoundTag();
        spot.putInt("x", 5);
        spot.putInt("depth", 700);
        spot.putInt("z", -5);
        waypoint.put("spot", spot);
        waypoint.putBoolean("shown", true);
        shared.put("waypoint", waypoint);
        ListTag hidden = new ListTag();
        hidden.add(UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, new UUID(3, 4)).getOrThrow());
        shared.put("hidden_by", hidden);
        ListTag all = new ListTag();
        all.add(shared);
        CompoundTag crew = new CompoundTag();
        crew.put(
                "charter",
                CharterId.CODEC
                        .encodeStart(NbtOps.INSTANCE, new CharterId(new UUID(5, 6)))
                        .getOrThrow());
        crew.putInt("next", 4);
        crew.put("shared", all);
        ListTag crews = new ListTag();
        crews.add(crew);
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", 1);
        saved.put("crews", crews);
        var codec = SharedWaypoints.TYPE.codec();
        SharedWaypoints read = codec.parse(NbtOps.INSTANCE, saved).getOrThrow();
        Tag written = codec.encodeStart(NbtOps.INSTANCE, read).getOrThrow();
        expect(helper, written.equals(saved), "written back as %s, got %s", saved, written);

        // The most there can be: every name at its longest, in letters of three bytes, and hidden by all the others.
        waypoint.putString("name", "\u20ac".repeat(Waypoint.MAX_NAME));
        while (hidden.size() < 4) {
            hidden.add(hidden.getFirst().copy());
        }
        while (all.size() < 5 * WaypointState.MOST) {
            all.add(shared.copy());
        }
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        NbtIo.write(saved, new DataOutputStream(file));
        DeepCharter.LOGGER.info("[crew-map] all that five players can share is {} B", file.size());
        expect(helper, file.size() <= 56 * 1024, "all that five players can share is %s bytes", file.size());
        helper.succeed();
    }

    /** The record can hold more of a player's than they can have, as their own list was lost: what is sent still fits. */
    @GameTest(maxTicks = 200)
    public void moreThanThereCanBeIsStillSent(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer owner = opened(helper, "orphan-owner");
        TestCharters.found(helper, server, owner.player());
        for (int first : new int[] {1, 1 + WaypointState.MOST}) {
            List<Waypoint> own = IntStream.range(first, first + WaypointState.MOST)
                    .mapToObj(id -> new Waypoint(id, "Mine", WaypointMark.PLUS, SPOT, true))
                    .toList();
            owner.player()
                    .setAttached(
                            WaypointState.TYPE,
                            Versioned.of(new WaypointState(
                                    true,
                                    first + WaypointState.MOST,
                                    own,
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty())));
            own.forEach(waypoint -> Waypoints.handle(owner.player(), new Share(waypoint.id(), true)));
        }
        helper.startSequence()
                .thenWaitUntil(() -> expect(
                        helper,
                        told(owner).mine().size() == WaypointState.MOST,
                        "%s ids were sent",
                        told(owner).mine().size()))
                .thenExecute(() -> CrewWaypointsPayload.CODEC.encode(Unpooled.buffer(), told(owner)))
                .thenSucceed();
    }

    @GameTest
    public void unreadableOnesShareNothingAndNeverThrow(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer owner = opened(helper, "unreadable-owner");
        TestCharters.found(helper, server, owner.player());
        Waypoints.handle(owner.player(), new Add("Mine", WaypointMark.PLUS, SPOT));
        UnreadableChecks.assertSavedDataNoThrow(
                helper,
                "shared waypoints",
                server,
                SharedWaypoints.TYPE,
                Map.of(
                        "share", () -> Waypoints.handle(owner.player(), new Share(1, true)),
                        "rename", () -> Waypoints.handle(owner.player(), new Change(1, "Other", WaypointMark.RING)),
                        "hide", () -> Waypoints.handle(owner.player(), new ShowCrews(1, false)),
                        "leave", () -> Charters.leave(server, owner.player().getUUID())));
        expect(helper, Waypoints.of(owner.player()).waypoints().size() == 1, "the player's own stay");
        helper.succeed();
    }
}
