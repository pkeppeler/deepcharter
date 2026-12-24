package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Add;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Change;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Follow;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Remove;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Show;
import io.github.pkeppeler.deepcharter.waypoint.WaypointState;
import io.github.pkeppeler.deepcharter.waypoint.Waypoints;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.impl.attachment.AttachmentTypeImpl;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The server's side of the player's own waypoints (#2289): who may place one, what a request may do, that they outlast
 * a death, which one has the line once a wreck lies, and that nobody else is sent them.
 */
public class WaypointTest {
    private static final Waypoint.Spot SPOT = new Waypoint.Spot(12, 40, -7);

    /** The state of a player who may place waypoints and has none. */
    private static final WaypointState OPENED =
            new WaypointState(true, 1, List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    /** A player who may place waypoints. */
    private static ServerPlayer opened(GameTestHelper helper, String name) {
        ServerPlayer player = MockPlayers.join(helper, name).player();
        player.setAttached(WaypointState.TYPE, Versioned.of(OPENED));
        return player;
    }

    /** Seats {@code player} in a new pod with Map memory. */
    private static PodEntity board(GameTestHelper helper, ServerPlayer player) {
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(3.5, 2, 3.5));
        ScannerPods.fit(helper.getLevel().getServer(), player, pod, ComponentTrack.MAP_MEMORY, 1);
        expect(helper, player.startRiding(pod), "the player boards");
        return pod;
    }

    private static List<String> names(ServerPlayer player) {
        return Waypoints.of(player).waypoints().stream().map(Waypoint::name).toList();
    }

    private static void add(ServerPlayer player, String name) {
        Waypoints.handle(player, new Add(name, WaypointMark.RING, SPOT));
    }

    @GameTest(maxTicks = 100)
    public void aPodWithMapMemoryOpensThemForGood(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "waypoint-opens");
        ServerPlayer player = mock.player();
        add(player, "Too early");
        expect(helper, names(player).isEmpty(), "none before Map memory, got %s", names(player));
        PodEntity pod = board(helper, player);
        // The server's own tick finds them aboard.
        helper.startSequence()
                .thenWaitUntil(() -> expect(helper, Waypoints.of(player).unlocked(), "opened aboard the pod"))
                .thenExecute(() -> {
                    player.stopRiding();
                    pod.discard();
                    add(player, "On foot, the pod gone");
                    expect(helper, names(player).size() == 1, "one on foot, got %s", names(player));
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    long told = mock.chatMessages().stream()
                            .filter(line -> line.getString().contains("yours for good"))
                            .count();
                    expect(helper, told == 1, "the player is told once, not %s times", told);
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 60)
    public void aPodWithoutMapMemoryOpensNone(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.join(helper, "waypoint-no-memory").player();
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(3.5, 2, 3.5));
        expect(helper, player.startRiding(pod), "the player boards");
        // Longer than the server's own check takes to come round.
        helper.startSequence()
                .thenIdle(25)
                .thenExecute(() -> {
                    expect(helper, player.getVehicle() == pod, "the player still sits in it");
                    expect(helper, !Waypoints.of(player).unlocked(), "a ride without Map memory opens nothing");
                    add(player, "Refused");
                    expect(
                            helper,
                            names(player).isEmpty() && !Waypoints.of(player).unlocked(),
                            "nor does asking for one, got %s",
                            names(player));
                })
                .thenSucceed();
    }

    @GameTest
    public void aPlayerNamesMarksHidesAndRemovesThem(GameTestHelper helper) {
        ServerPlayer player = opened(helper, "waypoint-edits");
        add(player, "  \u00a7cGold\u00a7r vein\n ");
        Waypoint gold = Waypoints.of(player).waypoints().getFirst();
        expect(
                helper,
                gold.equals(new Waypoint(1, "cGoldr vein", WaypointMark.RING, SPOT, true)),
                "a new one with no formatting code in its name, got %s",
                gold);
        Waypoints.handle(player, new Change(1, "Silver", WaypointMark.PLUS));
        Waypoints.handle(player, new Show(1, false));
        gold = Waypoints.of(player).waypoints().getFirst();
        expect(
                helper,
                gold.equals(new Waypoint(1, "Silver", WaypointMark.PLUS, SPOT, false)),
                "another name and mark, hidden, in the same place, got %s",
                gold);
        Waypoints.handle(player, new Change(1, " \u00a7 ", WaypointMark.PLUS));
        expect(helper, names(player).equals(List.of("Silver")), "no blank name, got %s", names(player));
        add(player, "Second");
        Waypoints.handle(player, new Remove(1));
        add(player, "Third");
        expect(
                helper,
                Waypoints.of(player).waypoints().stream()
                        .map(Waypoint::id)
                        .toList()
                        .equals(List.of(2, 3)),
                "an id is not given twice, got %s",
                Waypoints.of(player).waypoints());
        helper.succeed();
    }

    @GameTest
    public void whatCannotBeIsRefused(GameTestHelper helper) {
        ServerPlayer player = opened(helper, "waypoint-refused");
        // level-height: the rule is about the whole world's top and bottom, not a layer's
        int deepest = Depth.of(player.level(), player.level().getMinY());
        // level-height: as above
        int highest = Depth.of(player.level(), player.level().getMaxY());
        for (Waypoint.Spot off : List.of(
                new Waypoint.Spot(0, deepest + 1, 0),
                new Waypoint.Spot(0, highest - 1, 0),
                new Waypoint.Spot(Integer.MIN_VALUE, 40, 0),
                new Waypoint.Spot(0, 40, 40_000_000))) {
            Waypoints.handle(player, new Add("Off the world", WaypointMark.RING, off));
        }
        expect(helper, names(player).isEmpty(), "none off the world, got %s", names(player));
        Waypoints.handle(player, new Add("Lowest", WaypointMark.RING, new Waypoint.Spot(0, deepest, 0)));
        for (int i = 1; i < WaypointState.MOST + 3; i++) {
            add(player, "Number " + i);
        }
        expect(
                helper,
                names(player).size() == WaypointState.MOST
                        && names(player).getLast().equals("Number " + (WaypointState.MOST - 1)),
                "no more than %s, and the first ones stay, got %s",
                WaypointState.MOST,
                names(player));
        Waypoints.handle(player, new Follow(Optional.of(999)));
        Waypoints.handle(player, new Remove(999));
        expect(
                helper,
                Waypoints.of(player).followed().isEmpty() && names(player).size() == WaypointState.MOST,
                "one that is not there changes nothing");
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        expect(
                helper,
                nether != null && !Waypoints.worksIn(nether, 64) && Waypoints.worksIn(player.level(), 64),
                "they work in the mine's own world and not in the Nether");
        String emoji = "a".repeat(Waypoint.MAX_NAME - 1) + "\uD83D\uDE00";
        expect(
                helper,
                Waypoint.clean(emoji).equals("a".repeat(Waypoint.MAX_NAME - 1)),
                "a character is not cut in half, got %s",
                Waypoint.clean(emoji));
        helper.succeed();
    }

    @GameTest
    public void oneIsFollowedAndANewWreckTakesTheLine(GameTestHelper helper) {
        ServerPlayer player = opened(helper, "waypoint-follows");
        add(player, "One");
        add(player, "Two");
        Waypoints.handle(player, new Show(2, false));
        Waypoints.handle(player, new Follow(Optional.of(2)));
        expectFollowed(helper, player, Optional.of(2), "the one the player follows");
        expect(helper, Waypoints.of(player).find(2).orElseThrow().shown(), "following a hidden one shows it");

        Optional<UUID> first = Optional.of(UUID.randomUUID());
        Waypoints.seeWreck(player, first, true);
        expectFollowed(helper, player, Optional.empty(), "a new wreck");
        Waypoints.seeWreck(player, first, false);
        expectFollowed(helper, player, Optional.of(2), "the one before, with the wreck home");
        Waypoints.seeWreck(player, first, true);
        expectFollowed(helper, player, Optional.of(2), "still that one: a tow makes no new wreck");
        Waypoints.seeWreck(player, Optional.empty(), false);
        expectFollowed(helper, player, Optional.of(2), "still that one, with the Mole restored");

        // The next one, with another in its place before the owner is back: each is new, and what it took is kept.
        Waypoints.seeWreck(player, Optional.of(UUID.randomUUID()), true);
        Waypoints.seeWreck(player, Optional.of(UUID.randomUUID()), true);
        expectFollowed(helper, player, Optional.empty(), "the last wreck");
        Waypoints.seeWreck(player, Optional.empty(), false);
        expectFollowed(helper, player, Optional.of(2), "the one before both");

        Waypoints.seeWreck(player, first, true);
        Waypoints.handle(player, new Follow(Optional.of(1)));
        Waypoints.seeWreck(player, first, true);
        expectFollowed(helper, player, Optional.of(1), "the one chosen over the wreck");
        Waypoints.seeWreck(player, Optional.of(UUID.randomUUID()), true);
        Waypoints.handle(player, new Follow(Optional.empty()));
        Waypoints.seeWreck(player, Optional.empty(), false);
        expectFollowed(helper, player, Optional.empty(), "none: the player chose the wreck");

        Waypoints.handle(player, new Follow(Optional.of(1)));
        Waypoints.handle(player, new Show(1, false));
        expectFollowed(helper, player, Optional.empty(), "the wreck, once the followed one is hidden");
        Waypoints.handle(player, new Follow(Optional.of(2)));
        Waypoints.handle(player, new Remove(2));
        expectFollowed(helper, player, Optional.empty(), "the wreck, once the followed one is removed");
        helper.succeed();
    }

    private static void expectFollowed(GameTestHelper helper, ServerPlayer player, Optional<Integer> id, String what) {
        Optional<Integer> now = Waypoints.of(player).followed();
        expect(helper, now.equals(id), "the line is for %s: %s, got %s", what, id, now);
    }

    @GameTest
    public void theyOutlastADeath(GameTestHelper helper) {
        ServerPlayer player = opened(helper, "waypoint-dies");
        add(player, "Kept");
        Waypoints.handle(player, new Follow(Optional.of(1)));
        WaypointState before = Waypoints.of(player);
        ServerPlayer after =
                helper.getLevel().getServer().getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
        expect(helper, after != player, "the player is a new one");
        expect(helper, Waypoints.of(after).equals(before), "with the same waypoints, got %s", Waypoints.of(after));
        helper.succeed();
    }

    /**
     * The rule Fabric asks for each client before it sends an attachment. A mock's client takes part in no sync, so
     * what goes out cannot be read from its packets.
     */
    @GameTest
    public void nobodyElseIsSentThem(GameTestHelper helper) {
        ServerPlayer owner = MockPlayers.join(helper, "waypoint-owner").player();
        ServerPlayer other = MockPlayers.join(helper, "waypoint-other").player();
        if (!(WaypointState.TYPE instanceof AttachmentTypeImpl<?> type) || type.syncPredicate() == null) {
            throw failure(helper, "the waypoints are synced by Fabric's own attachment type");
        }
        expect(helper, type.syncPredicate().test(owner, owner), "the owner is sent their waypoints");
        expect(helper, !type.syncPredicate().test(owner, other), "a player beside them is not");
        helper.succeed();
    }

    @GameTest
    public void aSavedStateLoadsAsItWas(GameTestHelper helper) {
        // Literal, as a world saved by this version has it.
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", 1);
        saved.putBoolean("unlocked", true);
        saved.putInt("next_id", 9);
        saved.putInt("followed", 8);
        saved.putInt("before", 8);
        UUID wreck = new UUID(1, 2);
        saved.put("wreck", UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, wreck).getOrThrow());
        CompoundTag one = new CompoundTag();
        one.putInt("id", 8);
        one.putString("name", "Deep find");
        one.putString("mark", "hourglass");
        CompoundTag spot = new CompoundTag();
        spot.putInt("x", 5);
        spot.putInt("depth", 700);
        spot.putInt("z", -5);
        one.put("spot", spot);
        one.putBoolean("shown", false);
        ListTag list = new ListTag();
        list.add(one);
        saved.put("waypoints", list);
        WaypointState expected = new WaypointState(
                true,
                9,
                List.of(new Waypoint(8, "Deep find", WaypointMark.HOURGLASS, new Waypoint.Spot(5, 700, -5), false)),
                Optional.of(8),
                Optional.of(8),
                Optional.of(wreck));
        var codec = Optional.ofNullable(WaypointState.TYPE.persistenceCodec()).orElseThrow();
        Versioned<WaypointState> read = codec.parse(NbtOps.INSTANCE, saved).getOrThrow();
        expect(helper, read.equals(Versioned.of(expected)), "read as %s, got %s", expected, read);
        Tag written = codec.encodeStart(NbtOps.INSTANCE, read).getOrThrow();
        expect(helper, written.equals(saved), "written back as %s, got %s", saved, written);
        expect(
                helper,
                Stream.of(WaypointMark.values())
                        .map(WaypointMark::getSerializedName)
                        .toList()
                        .equals(List.of("diamond", "square", "circle", "plus", "hourglass", "ring", "frame", "bars")),
                "the saved names of the marks do not change");
        for (int i = 0; i < WaypointState.MOST + 5; i++) {
            list.add(one.copy());
        }
        Versioned<WaypointState> tooLong = codec.parse(NbtOps.INSTANCE, saved).getOrThrow();
        expect(
                helper,
                tooLong instanceof Versioned.Readable<WaypointState> held
                        && held.value().waypoints().size() == WaypointState.MOST,
                "an edited save with too many is held to what the client takes");
        helper.succeed();
    }

    /** The client offers it once aboard, so one asked for before the server's next check is not lost. */
    @GameTest
    public void oneAskedForAsSoonAsThePlayerIsAboardIsPlaced(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.join(helper, "waypoint-at-once").player();
        PodEntity pod = board(helper, player);
        add(player, "At once");
        pod.discard();
        expect(helper, names(player).equals(List.of("At once")), "placed in the same tick, got %s", names(player));
        helper.succeed();
    }

    @GameTest
    public void noneIsPlacedInTheNether(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel nether = Optional.ofNullable(server.getLevel(Level.NETHER)).orElseThrow();
        MockPlayer mock = MockPlayers.join(server, "waypoint-nether", nether, new Vec3(0.5, 100, 0.5));
        try {
            mock.player().setAttached(WaypointState.TYPE, Versioned.of(OPENED));
            add(mock.player(), "Not here");
            expect(helper, names(mock.player()).isEmpty(), "none in the Nether, got %s", names(mock.player()));
        } finally {
            mock.leave();
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 60)
    public void unreadableOnesAreKeptAndNothingThrows(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.join(helper, "waypoint-unreadable").player();
        UnreadableChecks.makeUnreadable(player, WaypointState.TYPE);
        Versioned<WaypointState> before = player.getAttached(WaypointState.TYPE);
        UnreadableChecks.assertNoThrow(
                helper,
                "waypoints",
                Map.of(
                        "read", () -> Waypoints.of(player),
                        "add", () -> add(player, "Lost"),
                        "follow", () -> Waypoints.handle(player, new Follow(Optional.of(1))),
                        "wreck", () -> Waypoints.seeWreck(player, Optional.of(new UUID(1, 2)), true)));
        PodEntity pod = board(helper, player);
        // Aboard, the server's tick would open them.
        helper.runAfterDelay(25, () -> {
            expect(
                    helper,
                    before != null && before.equals(player.getAttached(WaypointState.TYPE)),
                    "the saved data is left as it was");
            pod.discard();
            helper.succeed();
        });
    }
}
