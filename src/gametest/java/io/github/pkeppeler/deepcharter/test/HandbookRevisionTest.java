package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookReadPayload;
import io.github.pkeppeler.deepcharter.handbook.HandbookSyncPayload;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.handbook.Revisions;
import io.github.pkeppeler.deepcharter.test.support.Failures;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionEvents;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

/** The handbook's revisions (#2753): which a charter is at, how a client hears of it, and the marks of what changed. */
public class HandbookRevisionTest {
    private static final Identifier T18 = id("t18");
    private static final String CLAUSES = "deepcharter.handbook.appendix.page.2";
    private static final Identifier CLAUSES_MARK = Revisions.passage(CLAUSES + ".rev2");

    /** The steps done at the last delivery to each player it has a key for, noted after the mod's own listeners ran. */
    private static final Map<UUID, Set<Identifier>> AT_DELIVERY = new ConcurrentHashMap<>();

    static {
        // A phase of its own: the loader shuffles the mods in development, so the tests may be made before the mod
        // has registered its listeners.
        Identifier afterTheMod = id("after_the_mod");
        TransmissionEvents.DELIVERED.addPhaseOrdering(Event.DEFAULT_PHASE, afterTheMod);
        TransmissionEvents.DELIVERED.register(
                afterTheMod,
                (server, charter, player, transmission) -> AT_DELIVERY.computeIfPresent(
                        player.getUUID(), (id, before) -> Set.copyOf(HandbookProgress.completedFor(server, id))));
    }

    @GameTest
    public void aCharterIsAtRevisionTwoOnceT18HasFiredForIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        MockPlayer crew = MockPlayers.join(helper, "Crew");
        MockPlayer other = MockPlayers.join(helper, "Other");
        MockPlayer alone = MockPlayers.join(helper, "Alone");
        CharterId charter = found(helper, server, director);
        found(helper, server, other);
        Failures.expect(
                helper, Charters.apply(server, crew.player().getUUID(), charter).isEmpty(), "applying");
        Failures.expect(
                helper,
                Charters.approve(
                                server,
                                director.player().getUUID(),
                                crew.player().getUUID())
                        .isEmpty(),
                "approving");

        expectRevision(helper, server, director, 1);
        Transmissions.fire(server, charter, id("t17"));
        expectRevision(helper, server, director, 1);

        Transmissions.fire(server, charter, T18);
        expectRevision(helper, server, director, 2);
        expectRevision(helper, server, crew, 2);
        expectRevision(helper, server, other, 1);
        expectRevision(helper, server, alone, 1);
        helper.succeed();
    }

    @GameTest
    public void theMembersAreSentTheRevisionWhenItArrives(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        director.announceChannel(HandbookSyncPayload.TYPE);
        CharterId charter = found(helper, server, director);
        helper.runAfterDelay(2, () -> {
            expectLastSent(helper, director, 1);
            Transmissions.fire(server, charter, T18);
            helper.runAfterDelay(2, () -> {
                expectLastSent(helper, director, 2);
                helper.succeed();
            });
        });
    }

    /**
     * A catch-up files the earlier messages and delivers only the latest, so T18 may arrive with no delivery of its
     * own. The member here is on the crew without the charter's events, so nothing but the delivery sends their sync.
     */
    @GameTest
    public void aCrewMemberWhoIsFiledT18WithALaterMessageHasTheRevisionAtOnce(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        MockPlayer crew = MockPlayers.join(helper, "Crew");
        crew.announceChannel(HandbookSyncPayload.TYPE);
        CharterId charter = found(helper, server, director);
        CharterData charters = CharterData.get(server);
        Failures.expect(helper, charters.apply(crew.player().getUUID(), charter).isEmpty(), "applying");
        Failures.expect(
                helper,
                charters.approve(director.player().getUUID(), crew.player().getUUID())
                        .isEmpty(),
                "approving");
        TransmissionData data = TransmissionData.get(server);
        data.fire(charter, TransmissionCatalog.require(T18));
        data.fire(charter, TransmissionCatalog.require(id("surface_arrival")));
        helper.runAfterDelay(2, () -> {
            Failures.expect(
                    helper, crew.payloadsOf(HandbookSyncPayload.class).isEmpty(), "no sync before the catch-up");
            Transmissions.onJoined(server, data, charter, crew.player().getUUID());
            helper.runAfterDelay(2, () -> {
                expectLastSent(helper, crew, 2);
                helper.succeed();
            });
        });
    }

    /**
     * A login delivers what is waiting, and so syncs, before the login's refresh. A step the refresh records after that
     * sync would pop up as a new one, so the delivery must find it recorded already.
     */
    @GameTest
    public void aDeliveryAtLoginFindsTheStepsTheLoginRecords(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer first = MockPlayers.join(helper, "Director");
        UUID director = first.player().getUUID();
        first.leave();
        // A charter saved without its steps: nothing but the login records them.
        CharterId charter = CharterId.random();
        Failures.expect(
                helper,
                CharterData.get(server)
                        .found(director, "Rev " + director.toString().substring(0, 8), charter)
                        .isEmpty(),
                "founding");
        TransmissionData.get(server).fire(charter, TransmissionCatalog.require(id("surface_arrival")));
        AT_DELIVERY.put(director, Set.of());
        MockPlayers.join(helper, "Director", director);
        Set<Identifier> atDelivery = Objects.requireNonNull(AT_DELIVERY.remove(director));
        Failures.expect(
                helper,
                atDelivery.contains(HandbookProgress.JOIN_CHARTER),
                "the login should deliver the waiting message with the steps recorded, found: %s",
                atDelivery);
        helper.succeed();
    }

    /** A sign-on is recorded before the handbook is sent: else the step reaches the client later, and pops up as new. */
    @GameTest
    public void theSyncAtADeliveryCarriesTheStepsItRecords(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        director.announceChannel(HandbookSyncPayload.TYPE);
        UUID id = director.player().getUUID();
        // A charter saved without its steps: nothing but the delivery records them.
        CharterId charter = CharterId.random();
        Failures.expect(
                helper,
                CharterData.get(server)
                        .found(id, "Rev " + id.toString().substring(0, 8), charter)
                        .isEmpty(),
                "founding");
        TransmissionData data = TransmissionData.get(server);
        data.fire(charter, TransmissionCatalog.require(id("surface_arrival")));
        Transmissions.onJoined(server, data, charter, id);
        helper.runAfterDelay(2, () -> {
            List<HandbookSyncPayload> sent = director.payloadsOf(HandbookSyncPayload.class);
            Failures.expect(
                    helper,
                    !sent.isEmpty() && sent.getFirst().completed().contains(HandbookProgress.JOIN_CHARTER),
                    "the delivery's sync should carry the sign-on: %s",
                    sent);
            helper.succeed();
        });
    }

    @GameTest
    public void unreadableTransmissionsLeaveTheBookAtRevisionOne(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        CharterId charter = found(helper, server, director);
        Transmissions.fire(server, charter, T18);
        TransmissionData unreadable = TransmissionData.CODEC
                .parse(NbtOps.INSTANCE, UnreadableChecks.futureData())
                .getOrThrow();
        WorldData.with(server, TransmissionData.TYPE, unreadable, () -> expectRevision(helper, server, director, 1));
        expectRevision(helper, server, director, 2);
        helper.succeed();
    }

    @GameTest
    public void aChangedPassageCanBeMarkedReadOnceItsRevisionHasCome(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        CharterId charter = found(helper, server, director);

        HandbookReadPayload.handle(server, director.player(), CLAUSES_MARK);
        Failures.expect(helper, !ReadMarks.isRead(director.player(), CLAUSES_MARK), "no mark before the revision");

        Transmissions.fire(server, charter, T18);
        for (Identifier refused : List.of(
                Revisions.passage(CLAUSES + ".rev3"),
                Revisions.passage(CLAUSES),
                Revisions.passage("deepcharter.handbook.nothing.rev2"),
                id("passage/"))) {
            HandbookReadPayload.handle(server, director.player(), refused);
            Failures.expect(helper, !ReadMarks.isRead(director.player(), refused), "no mark for %s", refused);
        }
        HandbookReadPayload.handle(server, director.player(), CLAUSES_MARK);
        Failures.expect(
                helper, ReadMarks.isRead(director.player(), CLAUSES_MARK), "the changed passage is marked read");
        helper.succeed();
    }

    @GameTest
    public void theNewestTextAtOrBelowTheRevisionIsShown(GameTestHelper helper) {
        Set<String> keys = Set.of("a", "a.rev2", "a.rev4", "b");
        for (String[] shown : new String[][] {
            {"a", "1", "a"},
            {"a", "2", "a.rev2"},
            {"a", "3", "a.rev2"},
            {"a", "5", "a.rev4"},
            {"b", "5", "b"}
        }) {
            String key = Revisions.key(shown[0], Integer.parseInt(shown[1]), keys::contains);
            Failures.expect(helper, key.equals(shown[2]), "%s at revision %s is %s", shown[0], shown[1], key);
        }
        helper.succeed();
    }

    private static CharterId found(GameTestHelper helper, MinecraftServer server, MockPlayer director) {
        String name = "Rev " + UUID.randomUUID().toString().substring(0, 8);
        Failures.expect(
                helper,
                Charters.found(server, director.player().getUUID(), name).isEmpty(),
                "founding");
        return Charters.findByName(server, name).orElseThrow().id();
    }

    private static void expectRevision(GameTestHelper helper, MinecraftServer server, MockPlayer player, int revision) {
        int found = Revisions.of(server, player.player().getUUID());
        Failures.expect(
                helper,
                found == revision,
                "%s is at revision %s, not %s",
                player.player().getGameProfile().name(),
                found,
                revision);
    }

    private static void expectLastSent(GameTestHelper helper, MockPlayer player, int revision) {
        List<HandbookSyncPayload> sent = player.payloadsOf(HandbookSyncPayload.class);
        Failures.expect(
                helper,
                !sent.isEmpty() && sent.getLast().revision() == revision,
                "the last sync should carry revision %s: %s",
                revision,
                sent);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }
}
