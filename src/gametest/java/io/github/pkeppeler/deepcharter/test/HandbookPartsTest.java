package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.ControlSheet;
import io.github.pkeppeler.deepcharter.handbook.HandbookParts;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.HandbookReadPayload;
import io.github.pkeppeler.deepcharter.handbook.HandbookRegistry;
import io.github.pkeppeler.deepcharter.handbook.HandbookTuning;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.handbook.Revisions;
import io.github.pkeppeler.deepcharter.test.support.Failures;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

/** The read marks of the handbook's parts (#2767): which the server takes, and what a world from before them keeps. */
public class HandbookPartsTest {
    private static final Identifier WELCOME = id("welcome");
    private static final Identifier FUEL = id("fuel_is_life");

    @GameTest
    public void aPartIsMarkedReadOnlyOnceTheReadersBookHoldsIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        CharterId charter = found(helper, server, director);
        Identifier signed = text(WELCOME, 1);
        Identifier moles = text(WELCOME, 3);
        Identifier flying = Revisions.passage(ControlSheet.FLYING.titleKey());
        Identifier contract = Revisions.passage(HandbookParts.contractKey(1));

        view(server, director, signed, moles, flying, contract, text(WELCOME, 4), text(id("nothing"), 1));
        expectRead(helper, director, signed);
        expectUnread(helper, director, moles, flying, contract);

        complete(server, charter, "meet_the_mole/board_mole", "every_sale_counts/sell_ore");
        view(server, director, moles, flying, contract, text(WELCOME, 4), text(id("nothing"), 1));
        expectRead(helper, director, moles, flying, contract);
        expectUnread(helper, director, text(WELCOME, 4), text(id("nothing"), 1));
        helper.succeed();
    }

    /**
     * A player saved before parts had marks: the chapter they read keeps all it holds read, so do the controls and
     * Appendix A, which never said NEW; the chapter they had not opened stays unread. What is bound later is new.
     */
    @GameTest
    public void aWorldFromBeforeKeepsWhatWasReadRead(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        CharterId charter = found(helper, server, director);
        complete(server, charter, "meet_the_mole/board_mole", "fuel_is_life/fly_mole", "every_sale_counts/sell_ore");
        set(director, WELCOME);

        HandbookParts.settle(server, director.player());
        expectRead(
                helper,
                director,
                WELCOME,
                text(WELCOME, 1),
                text(WELCOME, 3),
                Revisions.passage(ControlSheet.FLYING.titleKey()),
                Revisions.passage(HandbookParts.contractKey(1)));
        expectUnread(
                helper,
                director,
                text(WELCOME, 2),
                text(FUEL, 1),
                Revisions.passage(ControlSheet.SCANNER.titleKey()),
                Revisions.passage(HandbookParts.contractKey(2) + ".rev2"));

        complete(server, charter, "back_online/power_town");
        HandbookParts.settle(server, director.player());
        expectUnread(helper, director, text(WELCOME, 2));
        helper.succeed();
    }

    /** Nothing is marked while the player's record or the handbook's cannot be read; the next join does it then. */
    @GameTest
    public void unreadableRecordsAreTriedAgain(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        found(helper, server, director);
        set(director, WELCOME);
        HandbookProgressData unreadable = HandbookProgressData.CODEC
                .parse(NbtOps.INSTANCE, UnreadableChecks.futureData())
                .getOrThrow();
        WorldData.with(
                server, HandbookProgressData.TYPE, unreadable, () -> HandbookParts.settle(server, director.player()));
        expectUnread(helper, director, text(WELCOME, 1));

        UnreadableChecks.makeUnreadable(director.player(), HandbookRegistry.READ_MARKS);
        HandbookParts.settle(server, director.player());
        Failures.expect(helper, !ReadMarks.isReadable(director.player()), "unreadable marks are left as they are");

        set(director, WELCOME);
        HandbookParts.settle(server, director.player());
        expectRead(helper, director, text(WELCOME, 1));
        helper.succeed();
    }

    /** A flood of requests is dropped past what a person paging through the book can send in a second. */
    @GameTest(maxTicks = 60)
    public void aFloodOfReadRequestsIsDropped(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer director = MockPlayers.join(helper, "Director");
        found(helper, server, director);
        for (int sent = 0; sent < HandbookTuning.DEFAULT.readsPerSecond(); sent++) {
            view(server, director, id("nothing"));
        }
        view(server, director, text(WELCOME, 1));
        expectUnread(helper, director, text(WELCOME, 1));
        helper.runAfterDelay(21, () -> {
            view(server, director, text(WELCOME, 1));
            expectRead(helper, director, text(WELCOME, 1));
            helper.succeed();
        });
    }

    /** Joining is what brings a player's marks to one a part: without it nothing else in the game would. */
    @GameTest
    public void joiningBringsThePlayersMarksToOneAPart(GameTestHelper helper) {
        MockPlayer player = MockPlayers.join(helper, "Joiner");
        expectRead(helper, player, id("hint/read_by_part"));
        helper.succeed();
    }

    @GameTest
    public void aNewPlayersFirstPagesAreUnread(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer player = MockPlayers.join(helper, "Newcomer");
        found(helper, server, player);
        HandbookParts.settle(server, player.player());
        expectUnread(helper, player, text(WELCOME, 1), Revisions.passage(ControlSheet.HANDBOOK.titleKey()));
        helper.succeed();
    }

    private static void view(MinecraftServer server, MockPlayer player, Identifier... marks) {
        for (Identifier mark : marks) {
            HandbookReadPayload.handle(server, player.player(), mark);
        }
    }

    /** Gives {@code player} the marks a save from before #2767 holds. */
    private static void set(MockPlayer player, Identifier read) {
        player.player().setAttached(HandbookRegistry.READ_MARKS, Versioned.of(new ReadMarks(Set.of(read))));
    }

    private static void complete(MinecraftServer server, CharterId charter, String... steps) {
        for (String step : steps) {
            HandbookProgressData.get(server).complete(charter, id("handbook/" + step));
        }
    }

    private static CharterId found(GameTestHelper helper, MinecraftServer server, MockPlayer director) {
        String name = "Parts " + UUID.randomUUID().toString().substring(0, 8);
        Failures.expect(
                helper,
                Charters.found(server, director.player().getUUID(), name).isEmpty(),
                "founding");
        return Charters.findByName(server, name).orElseThrow().id();
    }

    private static void expectRead(GameTestHelper helper, MockPlayer player, Identifier... marks) {
        for (Identifier mark : List.of(marks)) {
            Failures.expect(helper, ReadMarks.isRead(player.player(), mark), "%s should be read", mark);
        }
    }

    private static void expectUnread(GameTestHelper helper, MockPlayer player, Identifier... marks) {
        for (Identifier mark : List.of(marks)) {
            Failures.expect(helper, !ReadMarks.isRead(player.player(), mark), "%s should be unread", mark);
        }
    }

    private static Identifier text(Identifier chapter, int part) {
        return Revisions.passage(HandbookParts.textKey(chapter, part));
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }
}
