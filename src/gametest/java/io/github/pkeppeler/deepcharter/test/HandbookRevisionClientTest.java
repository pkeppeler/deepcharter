package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ClientHandbook;
import io.github.pkeppeler.deepcharter.client.handbook.ClientReadMarks;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.HandbookReadPayload;
import io.github.pkeppeler.deepcharter.handbook.Revisions;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import io.github.pkeppeler.deepcharter.test.support.HandbookSheets;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;

/**
 * Client GameTest for #2753: the book is Rev. 1 until T18 fires for the player's charter, and Rev. 2 from then on. A
 * changed page is unread until it is opened, and the arrival opens nothing by itself.
 */
public class HandbookRevisionClientTest implements FabricClientGameTest {
    private static final String NOTICE = "Rev. 2: see ▸ in Chapter 1 and Appendix A";
    private static final Identifier CHAPTER_ONE_MARK =
            Revisions.passage("deepcharter.handbook.chapter.deepcharter.welcome.text.1.rev2");
    private static final List<Identifier> CLAUSE_MARKS = List.of(
            Revisions.passage("deepcharter.handbook.appendix.page.2.rev2"),
            Revisions.passage("deepcharter.handbook.appendix.page.3.rev2"));
    private static final int WIDTH = 427;
    private static final int HEIGHT = 240;
    /** More sheets than Appendix A has at this size. */
    private static final int MAX_SHEETS = 12;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context,
                    "the player and the synced chapters",
                    client -> client.player != null && client.getConnection() != null);
            CharterId charter = singleplayer.getServer().computeOnServer(server -> {
                UUID player = server.getPlayerList().getPlayers().getFirst().getUUID();
                String name = "Rev " + UUID.randomUUID().toString().substring(0, 8);
                require(Charters.found(server, player, name).isEmpty(), "founding");
                CharterId founded =
                        Charters.findByName(server, name).orElseThrow().id();
                // The server marks a part read only in a book that holds it, so this charter has done everything.
                HandbookProgressData progress = HandbookProgressData.get(server);
                HandbookChapters.all(server).forEach(chapter -> {
                    chapter.value().directives().forEach(step -> progress.complete(founded, step.id()));
                    chapter.value().pages().forEach(step -> progress.complete(founded, step));
                });
                return founded;
            });
            context.waitTicks(5);
            context.runOnClient(HandbookRevisionClientTest::theBookAsIssued);
            HandbookScreen open = context.computeOnClient(HandbookRevisionClientTest::screen);

            singleplayer
                    .getServer()
                    .runOnServer(server -> Transmissions.fire(
                            server, charter, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t18")));
            ClientWait.until(context, "the client hears of Rev. 2", client -> ClientHandbook.revision() == 2);
            context.waitTicks(5);
            context.runOnClient(client -> require(client.gui.screen() == null, "a revision opens nothing by itself"));
            context.runOnClient(client -> {
                String chapter = text(open, chapterOne(client));
                require(chapter.contains("relocated"), "a book that was open keeps its revision: " + chapter);
            });
            context.runOnClient(HandbookRevisionClientTest::theRevisedBookBeforeItIsRead);
            ClientWait.until(
                    context,
                    "the server marks the changed pages read",
                    client -> ClientReadMarks.isRead(CHAPTER_ONE_MARK)
                            && CLAUSE_MARKS.stream().allMatch(ClientReadMarks::isRead));
            context.runOnClient(HandbookRevisionClientTest::theRevisedBookOnceRead);
        }
    }

    private static void theBookAsIssued(Minecraft client) {
        HandbookScreen screen = screen(client);
        require(!text(screen, 0).contains("Rev. 2"), "the book as issued has no revision line: " + text(screen, 0));
        String chapter = text(screen, chapterOne(client));
        require(chapter.contains("relocated") && !chapter.contains("▸"), "chapter 1 as issued: " + chapter);
        // Its last text runs on to a second sheet, which has to be seen too for the chapter to be read.
        HandbookSheets.next(screen);
        String clauses = contract(client, screen);
        require(
                clauses.contains("Retirement") && !clauses.contains("Friday") && !clauses.contains("▸"),
                "Appendix A as issued is redacted: " + clauses);
        String rows = text(screen, contents(client));
        require(chapterOneAndAppendixAreRead(rows), "no row of a page as issued and read is NEW: " + rows);
    }

    private static void theRevisedBookBeforeItIsRead(Minecraft client) {
        HandbookScreen screen = screen(client);
        String cover = text(screen, 0);
        require(cover.contains(NOTICE), "the cover says it is Rev. 2: " + cover);
        require(client.font.width("▸") > 0, "the font has ▸");
        marksAreRed(screen, "the cover");
        String before = text(screen, contents(client));
        require(
                before.contains("Welcome to Prosperity NEW"),
                "chapter 1's row is NEW while its changed page is unread: " + before);
        require(
                before.contains("Appendix A NEW"),
                "Appendix A's row is NEW while a changed clause is unread: " + before);
        String chapter = text(screen, chapterOne(client));
        require(chapter.contains("▸ Its workforce has been retained"), "chapter 1 at Rev. 2: " + chapter);
        marksAreRed(screen, "chapter 1");
        String clauses = contract(client, screen);
        for (String passage : List.of(
                "▸ Sec. 9",
                "Friday approved by the Company",
                "▸ Sec. 14",
                "Continuity Events are recorded",
                "▸ Sec. 17",
                "a seat on the Board",
                "Sec. 21")) {
            require(clauses.contains(passage), "Appendix A at Rev. 2 should read '" + passage + "': " + clauses);
        }
        require(!clauses.contains("xxxx"), "nothing is left redacted: " + clauses);
        text(screen, pageOf(client, page -> page instanceof HandbookPage.Contract));
        do {
            if (sheetText(screen).contains("▸")) {
                marksAreRed(screen, "a sheet of Appendix A");
            }
        } while (HandbookSheets.next(screen));
    }

    private static void theRevisedBookOnceRead(Minecraft client) {
        HandbookScreen screen = screen(client);
        require(text(screen, 0).contains(NOTICE), "the revision's line stays");
        String rows = text(screen, contents(client));
        require(chapterOneAndAppendixAreRead(rows), "no row is NEW once its changed page is opened: " + rows);
        require(text(screen, chapterOne(client)).contains("▸"), "the mark of a changed passage stays");
    }

    private static boolean chapterOneAndAppendixAreRead(String rows) {
        return rows.contains("Welcome to Prosperity DONE")
                && rows.contains("Appendix A")
                && !rows.contains("Appendix A NEW");
    }

    /** Each ▸ of the sheet in view is drawn in the red of NEW. */
    private static void marksAreRed(HandbookScreen screen, String where) {
        int red = Colors.rgb(HandbookScreenTuning.current().stampColor());
        List<Integer> colors = DrawnText.styleColors(screen, '▸');
        require(
                !colors.isEmpty() && colors.stream().allMatch(color -> color == red),
                "each ▸ on " + where + " is in the red of NEW " + red + ": " + colors);
    }

    /** A book as the game builds it, every chapter done, that marks what it shows through the server. */
    private static HandbookScreen screen(Minecraft client) {
        HandbookScreen screen = new HandbookScreen(
                pages(client),
                ClientReadMarks::isRead,
                entry -> ClientPlayNetworking.send(new HandbookReadPayload(entry)),
                List.of(),
                new HandbookMemory());
        screen.init(WIDTH, HEIGHT);
        return screen;
    }

    private static List<HandbookPage> pages(Minecraft client) {
        return ShippedHandbook.everyChapterFull(client);
    }

    private static int pageOf(Minecraft client, Predicate<HandbookPage> wanted) {
        List<HandbookPage> pages = pages(client);
        return pages.indexOf(pages.stream().filter(wanted).findFirst().orElseThrow());
    }

    private static int contents(Minecraft client) {
        return pageOf(client, page -> page instanceof HandbookPage.Contents);
    }

    private static int chapterOne(Minecraft client) {
        return pageOf(client, page -> page instanceof HandbookPage.Chapter);
    }

    /** What the sheets of page {@code page} draw, joined into one line. The flip to it is let finish. */
    private static String text(HandbookScreen screen, int page) {
        screen.goTo(page);
        settle(screen);
        return sheetText(screen);
    }

    private static void settle(HandbookScreen screen) {
        for (int tick = 0; tick < HandbookScreenTuning.current().flipTicks(); tick++) {
            screen.tick();
        }
    }

    /** What every sheet of every page of Appendix A draws, turned through to the end of the book with Next. */
    private static String contract(Minecraft client, HandbookScreen screen) {
        int first = pageOf(client, page -> page instanceof HandbookPage.Contract);
        List<String> sheets = new ArrayList<>(List.of(text(screen, first)));
        for (int turn = 0; turn < MAX_SHEETS; turn++) {
            screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0));
            settle(screen);
            sheets.add(sheetText(screen));
        }
        return String.join(" ", sheets);
    }

    private static String sheetText(HandbookScreen screen) {
        return DrawnText.of(screen).stream().map(Drawn::text).collect(Collectors.joining(" "));
    }
}
