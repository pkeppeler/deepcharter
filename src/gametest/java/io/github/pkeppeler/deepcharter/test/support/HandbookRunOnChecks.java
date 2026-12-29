package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.handbook.ClientHandbook;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPages;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.handbook.ControlSheet;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookParts;
import io.github.pkeppeler.deepcharter.handbook.Revisions;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The checks of #2767, that the parts of a page run on, which {@code HandbookPageFlowClientTest} runs in its world. How
 * many sheets the book takes, where the margin notes and the NEW of a part stand, which parts a sheet marks read, that
 * the book opens again at the part it was left at, and what the contents list. That test walks the text itself.
 */
public final class HandbookRunOnChecks {
    private static final Logger LOGGER = LoggerFactory.getLogger(HandbookRunOnChecks.class);
    private static final int HEIGHT = 240;
    private static final int SHORT = 140;
    private static final int WIDE = 427;
    private static final int NARROW = 320;
    private static final int LEFT_MOUSE = 1;
    /**
     * A GUI width and the most sheets the book may take there, 240 high. Since a chapter's texts stand under its steps
     * (#2788) it takes 29 and 21 at 427, 33 and 24 at 320. The room above that is for texts to come, not for setting
     * them looser.
     */
    private record Limit(int width, int everything, int afterTheOpening) {}

    private static final List<Limit> LIMITS = List.of(new Limit(WIDE, 30, 23), new Limit(NARROW, 34, 25));

    private static final int SAFETY = 5;

    private HandbookRunOnChecks() {}

    /** Every check, on books built by hand from the chapters the world synced. Client thread. */
    public static void all(Minecraft client) {
        int synced = ClientHandbook.revision();
        for (int revision : new int[] {Revisions.FIRST, 2}) {
            ClientHandbook.setRevision(revision);
            theBookIsShort(client, revision);
            eachMarginNoteStandsBesideItsPart(client);
        }
        ClientHandbook.setRevision(synced);
        theContentsListTheWholeBook(client);
        aSheetThatOpensInsideATopicNamesIt(client, WIDE);
        aSheetThatOpensInsideATopicNamesIt(client, NARROW);
        aNewPartIsMarkedWhereItStandsAndItsRowOpensIt(client);
        aBookNobodyOpenedMarksNoSinglePart(client);
        aPartBoundSinceTheStepsWereSeenIsMarked(client);
        aRowOfAnUnopenedChapterOpensItsSteps(client);
        aNewPartOfAClassifiedChapterIsNewOnItsRow(client);
        aNewPartWithoutARowIsMarkedWhereItStands(client);
        aSheetReadsOnlyThePartsThatEndOnIt(client);
        aPartOverTwoSheetsIsReadOnTheSecond(client);
        aSheetAResizeBroughtUpIsReadOnGoingBackToTheHandbook(client);
        theBookOpensAgainAtThePartItWasLeftAt(client);
    }

    private static void theBookIsShort(Minecraft client, int revision) {
        for (Limit limit : LIMITS) {
            int width = limit.width();
            // Unread parts carry a NEW, which takes room too; a page with nothing read carries none.
            Predicate<Identifier> mostlyUnread = id -> !id.getPath().startsWith("passage/")
                    || id.getPath().endsWith("text.1")
                    || id.getPath().endsWith("controls.handbook.title")
                    || id.getPath().endsWith("appendix.page.1");
            for (Predicate<Identifier> isRead : List.<Predicate<Identifier>>of(id -> true, mostlyUnread)) {
                int all = HandbookSheets.total(screen(ShippedHandbook.everythingFound(client), width, isRead));
                int opening = HandbookSheets.total(screen(ShippedHandbook.afterTheOpening(client), width, isRead));
                LOGGER.info(
                        "handbook sheets at {} x {}, Rev. {}, {}: {} with everything found, {} after the opening",
                        width,
                        HEIGHT,
                        revision,
                        isRead == mostlyUnread ? "unread" : "read",
                        all,
                        opening);
                require(
                        all <= limit.everything() && opening <= limit.afterTheOpening(),
                        "Rev. " + revision + ": the book has " + all + " sheets with everything found and " + opening
                                + " after the opening, more than " + limit);
            }
        }
    }

    /**
     * Each note's first line is level with a line of its own part, no two notes overlap, and none ends below the rule
     * above Back and Next. Read at heights down to the shortest sheet that every note fits, where notes push parts on.
     */
    private static void eachMarginNoteStandsBesideItsPart(Minecraft client) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        for (int width : List.of(WIDE, NARROW)) {
            for (int height = HEIGHT; height >= 150; height -= 6) {
                HandbookScreen screen = screen(pages, width, height, id -> true);
                for (int page = 0; page < pages.size(); page++) {
                    if (pages.get(page) instanceof HandbookPage.Chapter text) {
                        notesOf(screen, page, text, width + " x " + height);
                    }
                }
            }
        }
    }

    private static void notesOf(HandbookScreen screen, int page, HandbookPage.Chapter text, String at) {
        Deque<String> texts = new ArrayDeque<>();
        Deque<String> notes = new ArrayDeque<>();
        for (int part : text.parts()) {
            texts.add(squeezed(HandbookScreen.chapterText(text.id(), part).getString()));
            String margin = Revisions.key(
                    HandbookParts.textKey(text.id(), part) + ".margin",
                    ClientHandbook.revision(),
                    Language.getInstance()::has);
            notes.add(
                    Language.getInstance().has(margin)
                            ? squeezed(Component.translatable(margin).getString())
                            : "");
        }
        String closing = squeezed(
                Component.translatable(HandbookScreen.marginKey(text.id())).getString());
        HandbookSheets.open(screen, page);
        String restOfPart = "";
        String note = "";
        do {
            List<Drawn> drawn = DrawnText.of(screen);
            int left = drawn.getFirst().box().x();
            int marginInk = Colors.opaque(HandbookScreenTuning.current().marginInkColor());
            List<Drawn> body = drawn.stream()
                    .filter(line -> line.box().x() == left && line.color() != marginInk)
                    .skip(headingLines(text, drawn, left))
                    .toList();
            Deque<Drawn> margin = new ArrayDeque<>(
                    drawn.stream().filter(line -> line.color() == marginInk).toList());
            dropClosing(margin, closing);
            int noteEnd = 0;
            for (int index = 0; index < body.size(); index++) {
                if (restOfPart.isEmpty()) {
                    restOfPart = texts.remove();
                    note = notes.remove();
                    if (!note.isEmpty()) {
                        String where = at + ", chapter " + text.number() + ", note '" + note + "'";
                        require(!margin.isEmpty(), where + " is on the sheet its part starts on");
                        int top = margin.getFirst().box().y();
                        int last = lastLineOf(body, index, restOfPart);
                        require(
                                top >= body.get(index).box().y() && top <= last,
                                where + " starts at " + top + ", beside its part's lines at "
                                        + body.get(index).box().y() + " to " + last);
                        require(top >= noteEnd, where + " starts below the note above it, at " + noteEnd);
                        while (!note.isEmpty()) {
                            Drawn line = margin.remove();
                            require(note.startsWith(squeezed(line.text())), where + " is drawn whole: " + line.text());
                            note = note.substring(squeezed(line.text()).length());
                            noteEnd = line.box().bottom();
                        }
                        require(noteEnd <= bottomOf(drawn), where + " ends at " + noteEnd + ", above the page counter");
                    }
                }
                String line = squeezed(body.get(index).text());
                require(restOfPart.startsWith(line), at + ": the text runs on in order: '" + line + "'");
                restOfPart = restOfPart.substring(line.length());
            }
            require(margin.isEmpty(), at + ": a margin note stands beside no part: " + margin);
            HandbookSheets.next(screen);
        } while (screen.page() == page);
        require(texts.isEmpty() && restOfPart.isEmpty(), at + ": every part is drawn");
    }

    /** Takes the chapter's own note, drawn last, off the end of {@code margin}: it is HandbookStepsChecks's. */
    private static void dropClosing(Deque<Drawn> margin, String closing) {
        String all = margin.stream().map(line -> squeezed(line.text())).collect(Collectors.joining());
        if (all.endsWith(closing)) {
            for (int left = closing.length(); left > 0; ) {
                left -= squeezed(margin.removeLast().text()).length();
            }
        }
    }

    /** The y of the last line that the part starting at {@code first} has on this sheet. */
    private static int lastLineOf(List<Drawn> body, int first, String part) {
        String rest = part;
        int last = body.get(first).box().y();
        for (int index = first; index < body.size() && !rest.isEmpty(); index++) {
            rest = rest.substring(
                    Math.min(rest.length(), squeezed(body.get(index).text()).length()));
            last = body.get(index).box().y();
        }
        return last;
    }

    /** The lines of the label and the title, which head every sheet of a chapter's text. */
    private static int headingLines(HandbookPage.Chapter text, List<Drawn> drawn, int left) {
        String rest = squeezed(text.chapter().title().getString());
        int lines = 1;
        List<Drawn> column =
                drawn.stream().filter(line -> line.box().x() == left).toList();
        while (!rest.isEmpty()) {
            rest = rest.substring(squeezed(column.get(lines).text()).length());
            lines++;
        }
        return lines;
    }

    /** The top of the page counter, which stands level with Back and Next. */
    private static int bottomOf(List<Drawn> drawn) {
        return drawn.stream()
                .filter(line -> line.text().matches("\\d+ / \\d+"))
                .mapToInt(line -> line.box().y())
                .findFirst()
                .orElseThrow();
    }

    private static void theContentsListTheWholeBook(Minecraft client) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        int contents = pageOf(pages, HandbookPage.Contents.class);
        for (int width : List.of(WIDE, NARROW)) {
            HandbookScreen screen = screen(pages, width, id -> !id.getPath().startsWith("passage/"));
            HandbookSheets.open(screen, contents);
            String rows = HandbookSheets.text(screen);
            require(
                    screen.contentsEntries((HandbookPage.Contents) pages.get(contents), 1)
                            .isEmpty(),
                    "at " + width + " the contents are one sheet: " + rows);
            require(
                    rows.contains("Controls NEW") && rows.contains("Appendix A NEW"),
                    "the controls and Appendix A have rows that say NEW: " + rows);
            for (Class<? extends HandbookPage> kind :
                    List.of(HandbookPage.Controls.class, HandbookPage.Contract.class)) {
                HandbookSheets.open(screen, contents);
                clickRow(screen, pages, contents, pageOf(pages, kind));
                require(screen.page() == pageOf(pages, kind), "its row opens the " + kind.getSimpleName());
            }
            HandbookScreen read = screen(pages, width, id -> true);
            require(rows.contains("7. Recovering Company Property"), "each chapter keeps its number: " + rows);
            List<HandbookScreen.ContentsEntry> boxes =
                    screen.contentsEntries((HandbookPage.Contents) pages.get(contents), 0);
            int step = boxes.get(1).top() - boxes.get(0).top();
            require(
                    boxes.get(7).top() - boxes.get(6).top() > step
                            && boxes.get(8).top() - boxes.get(7).top() == step,
                    "a space sets the controls and Appendix A off from the chapters: " + boxes);
            HandbookSheets.open(read, contents);
            require(!HandbookSheets.text(read).contains("NEW"), "a book that is read has no NEW");
        }
    }

    /**
     * Each sheet of the controls starts with a topic's title, or with the title of the topic it continues: only the
     * scanner's, the one topic too tall for a sheet.
     */
    private static void aSheetThatOpensInsideATopicNamesIt(Minecraft client, int width) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        int page = pageOf(pages, HandbookPage.Controls.class);
        List<String> titles = Stream.of(ControlSheet.values())
                .map(topic -> Component.translatable(topic.titleKey()).getString())
                .toList();
        HandbookScreen screen = screen(pages, width, id -> true);
        HandbookSheets.open(screen, page);
        String topic = "";
        int inside = 0;
        do {
            List<String> lines = DrawnText.of(screen).stream().map(Drawn::text).toList();
            require(lines.getFirst().equals("Controls"), "each sheet is headed Controls: " + lines);
            if (!titles.contains(lines.get(1))) {
                inside++;
                require(lines.get(1).equals(topic + " (continued)"), "a sheet inside " + topic + ": " + lines);
            }
            topic = lines.stream().filter(titles::contains).reduce(topic, (first, second) -> second);
            HandbookSheets.next(screen);
        } while (screen.page() == page);
        require(inside == 1, "only the scanner's topic is too long for one sheet, " + inside + " sheets open in one");
    }

    /** The last text of chapter 5 is new to a player who has read the rest. */
    private static void aNewPartIsMarkedWhereItStandsAndItsRowOpensIt(Minecraft client) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        int page = chapter(pages, SAFETY);
        HandbookPage.Chapter text = (HandbookPage.Chapter) pages.get(page);
        Identifier mark = mark(text, text.parts().getLast());
        for (int width : List.of(WIDE, NARROW)) {
            HandbookScreen screen = screen(pages, width, id -> !id.equals(mark));
            int contents = pageOf(pages, HandbookPage.Contents.class);
            HandbookSheets.open(screen, contents);
            String rows = HandbookSheets.text(screen);
            require(
                    rows.contains("Staying Safe on the Claim NEW") && rows.indexOf("NEW") == rows.lastIndexOf("NEW"),
                    "only chapter 5's row says NEW: " + rows);
            clickRow(screen, pages, contents, page);
            String sheet = HandbookSheets.text(screen);
            require(
                    screen.page() == page && sheet.contains("NEW Limpets crack seals"),
                    "its row opens the sheet with the new part, marked there: " + sheet);
            require(sheet.indexOf("NEW") == sheet.lastIndexOf("NEW"), "no other part is marked: " + sheet);
            int red = Colors.rgb(HandbookScreenTuning.current().stampColor());
            require(DrawnText.styleColors(screen, 'N').contains(red), "the NEW is in the red of the contents' NEW");
        }
    }

    private static void aBookNobodyOpenedMarksNoSinglePart(Minecraft client) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        HandbookScreen screen = screen(pages, WIDE, id -> false);
        HandbookSheets.open(screen, chapter(pages, 1));
        do {
            require(
                    !HandbookSheets.text(screen).contains("NEW"),
                    "a page nobody has opened is NEW as a whole, on its contents row: " + HandbookSheets.text(screen));
        } while (HandbookSheets.next(screen));
    }

    /** Of chapter 5 only its steps were seen, before it had a text: the texts bound since say NEW. */
    private static void aPartBoundSinceTheStepsWereSeenIsMarked(Minecraft client) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        int page = chapter(pages, SAFETY);
        Identifier chapter = ((HandbookPage.Chapter) pages.get(page)).id();
        HandbookScreen screen = screen(pages, WIDE, chapter::equals);
        HandbookSheets.open(screen, page);
        require(
                HandbookSheets.text(screen).contains("NEW Watch for hard landings"),
                "the first text is marked where it stands: " + HandbookSheets.text(screen));
    }

    /** In a window whose first sheet has room for the steps alone, the row still opens them, not the first text. */
    private static void aRowOfAnUnopenedChapterOpensItsSteps(Minecraft client) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        int contents = pageOf(pages, HandbookPage.Contents.class);
        HandbookScreen screen = screen(pages, WIDE, SHORT, id -> false);
        HandbookSheets.open(screen, chapter(pages, 1));
        String steps = HandbookSheets.text(screen);
        require(
                steps.contains("Sign on.") && !steps.contains("Prosperity went dark"),
                "setup: the first text falls to the second sheet: " + steps);
        HandbookSheets.open(screen, contents);
        clickRow(screen, pages, contents, chapter(pages, 1));
        require(HandbookSheets.text(screen).equals(steps), "the row opens the steps: " + HandbookSheets.text(screen));
    }

    /** Signing on binds a text of chapter 3, which is still classified: its row says NEW and opens it. */
    private static void aNewPartOfAClassifiedChapterIsNewOnItsRow(Minecraft client) {
        List<HandbookPage> pages =
                HandbookPages.of(ShippedHandbook.chapters(client), Set.of(step("welcome/join_charter")));
        int contents = pageOf(pages, HandbookPage.Contents.class);
        for (int width : List.of(WIDE, NARROW)) {
            HandbookScreen screen = screen(pages, width, id -> false);
            HandbookSheets.open(screen, contents);
            String rows = HandbookSheets.text(screen);
            require(rows.contains("CLASSIFIED NEW"), "chapter 3's classified row says NEW: " + rows);
            clickRow(screen, pages, contents, chapter(pages, 3));
            String sheet = HandbookSheets.text(screen);
            require(
                    screen.page() == chapter(pages, 3) && !sheet.contains("NEW"),
                    "its row opens the text, which says nothing more: " + sheet);
            HandbookScreen read = screen(pages, width, id -> true);
            HandbookSheets.open(read, contents);
            require(!HandbookSheets.text(read).contains("NEW"), "and nothing once it is read");
        }
    }

    /** The first hazard binds a text of chapter 5 long before the chapter has a row: the text itself says NEW. */
    private static void aNewPartWithoutARowIsMarkedWhereItStands(Minecraft client) {
        List<HandbookPage> pages = HandbookPages.of(
                ShippedHandbook.chapters(client), Set.of(step("welcome/join_charter"), step("met/hazard")));
        require(
                ((HandbookPage.Contents) pages.get(pageOf(pages, HandbookPage.Contents.class))).chapters() < SAFETY,
                "setup: chapter 5 has no row");
        HandbookScreen screen = screen(pages, WIDE, id -> false);
        HandbookSheets.open(screen, chapter(pages, SAFETY));
        require(
                HandbookSheets.text(screen).contains("NEW Watch for hard landings"),
                "the text is marked: " + HandbookSheets.text(screen));
    }

    private static Identifier step(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/" + path);
    }

    private static void aSheetReadsOnlyThePartsThatEndOnIt(Minecraft client) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        int page = chapter(pages, SAFETY);
        HandbookPage.Chapter text = (HandbookPage.Chapter) pages.get(page);
        List<Identifier> viewed = new ArrayList<>();
        HandbookScreen screen = screen(pages, WIDE, HEIGHT, id -> false, viewed::add, new HandbookMemory());
        HandbookSheets.open(screen, page);
        Set<Identifier> all = new HashSet<>();
        int sheets = 0;
        do {
            sheets++;
            String shown = squeezed(HandbookSheets.text(screen));
            Set<Identifier> expected = new HashSet<>();
            for (int part : text.parts()) {
                String start = squeezed(
                                HandbookScreen.chapterText(text.id(), part).getString())
                        .substring(0, 20);
                if (shown.contains(start)) {
                    expected.add(mark(text, part));
                }
            }
            Set<Identifier> marked = new HashSet<>(viewed);
            marked.removeIf(id -> !id.getPath().startsWith("passage/"));
            viewed.clear();
            require(
                    !expected.isEmpty() && marked.equals(expected),
                    "sheet " + sheets + " marks the parts that end on it and only those: " + expected + ", marked "
                            + marked);
            all.addAll(marked);
            HandbookSheets.next(screen);
        } while (screen.page() == page);
        require(sheets > 1 && all.size() == text.parts().size(), "setup: chapter 5 has several sheets, " + sheets);
    }

    /** On a short sheet the revised clauses of Appendix A run over two: the first alone does not read them. */
    private static void aPartOverTwoSheetsIsReadOnTheSecond(Minecraft client) {
        int synced = ClientHandbook.revision();
        ClientHandbook.setRevision(2);
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        Identifier clauses = Revisions.passage(HandbookParts.contractKey(2) + ".rev2");
        List<Identifier> viewed = new ArrayList<>();
        HandbookScreen screen = screen(pages, WIDE, SHORT, id -> false, viewed::add, new HandbookMemory());
        ClientHandbook.setRevision(synced);
        HandbookSheets.turnTo(screen, pageOf(pages, HandbookPage.Contract.class), List.of("Sec. 9 Retirement"));
        require(
                !HandbookSheets.text(screen).contains("training purposes"),
                "setup: the clauses run over two sheets: " + HandbookSheets.text(screen));
        require(!viewed.contains(clauses), "the first sheet alone does not read them");
        while (!HandbookSheets.text(screen).contains("training purposes")) {
            require(!viewed.contains(clauses), "nor does any before the last line");
            require(HandbookSheets.next(screen), "setup: the clauses end on a later sheet");
        }
        require(viewed.contains(clauses), "the sheet with their last line reads them");
    }

    /** A resize on the Notes tab may bring up a sheet nobody has seen: it is read once the handbook is shown again. */
    private static void aSheetAResizeBroughtUpIsReadOnGoingBackToTheHandbook(Minecraft client) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        List<Identifier> viewed = new ArrayList<>();
        HandbookScreen screen = screen(pages, WIDE, SHORT, id -> false, viewed::add, new HandbookMemory());
        HandbookSheets.open(screen, chapter(pages, SAFETY));
        screen.showNotes();
        List<Identifier> before = List.copyOf(viewed);
        screen.init(WIDE, HEIGHT);
        require(viewed.equals(before), "nothing of the handbook is read from the Notes tab: " + viewed);
        screen.showHandbook();
        require(viewed.size() > before.size(), "the taller sheet's parts are read, marked " + viewed);
    }

    /**
     * Chapter 5 is left on a later sheet; parts before the one at its top are bound meanwhile. The open book stays as
     * it is, and the next one opens on the sheet with that part, whatever its number now.
     */
    private static void theBookOpensAgainAtThePartItWasLeftAt(Minecraft client) {
        Map<Identifier, HandbookChapter> chapters = ShippedHandbook.chapters(client);
        Set<Identifier> all = ShippedHandbook.everything(client);
        Set<Identifier> before = new HashSet<>(all);
        HandbookChapter safety = List.copyOf(chapters.values()).get(SAFETY - 1);
        before.remove(safety.pages().get(0));
        before.remove(safety.pages().get(2));
        List<HandbookPage> held = HandbookPages.of(chapters, before);
        List<HandbookPage> full = HandbookPages.of(chapters, all);
        for (int width : List.of(WIDE, NARROW)) {
            HandbookMemory memory = new HandbookMemory();
            HandbookScreen open = screen(held, width, HEIGHT, id -> true, id -> {}, memory);
            HandbookSheets.open(open, chapter(held, SAFETY));
            require(HandbookSheets.next(open), "setup: chapter 5 has a second sheet");
            String sheet = HandbookSheets.text(open);
            HandbookPage.Chapter text = (HandbookPage.Chapter) held.get(chapter(held, SAFETY));
            String top = text.parts().stream()
                    .map(part -> HandbookScreen.chapterText(text.id(), part).getString())
                    .map(HandbookRunOnChecks::spaced)
                    .filter(sheet::contains)
                    .findFirst()
                    .orElseThrow();
            Set<Identifier> synced = ClientHandbook.completed();
            ClientHandbook.set(all);
            open.init(width, HEIGHT);
            require(HandbookSheets.text(open).equals(sheet), "the book that was open shows what it showed");
            ClientHandbook.set(synced);
            HandbookScreen again = screen(full, width, HEIGHT, id -> true, id -> {}, memory);
            require(
                    again.page() == chapter(full, SAFETY)
                            && HandbookSheets.text(again).contains(top),
                    "at " + width + " the book opens at '" + top + "': " + HandbookSheets.text(again));
        }
    }

    private static Identifier mark(HandbookPage.Chapter text, int part) {
        return Revisions.passage(HandbookParts.textKey(text.id(), part));
    }

    private static void clickRow(HandbookScreen screen, List<HandbookPage> pages, int contents, int page) {
        HandbookScreen.ContentsEntry row =
                screen.contentsEntries((HandbookPage.Contents) pages.get(contents), 0).stream()
                        .filter(entry -> entry.page() == page)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("the contents have no row for page " + page));
        screen.mouseClicked(
                new MouseButtonEvent(
                        row.left() + 2, (row.top() + row.bottom()) / 2.0, new MouseButtonInfo(LEFT_MOUSE, 0)),
                false);
        HandbookSheets.settle(screen);
    }

    private static int pageOf(List<HandbookPage> pages, Class<? extends HandbookPage> kind) {
        return pages.indexOf(pages.stream().filter(kind::isInstance).findFirst().orElseThrow());
    }

    /** The page of the text of chapter {@code number}. */
    private static int chapter(List<HandbookPage> pages, int number) {
        return pages.indexOf(pages.stream()
                .filter(page -> page instanceof HandbookPage.Chapter text && text.number() == number)
                .findFirst()
                .orElseThrow());
    }

    private static HandbookScreen screen(List<HandbookPage> pages, int width, Predicate<Identifier> isRead) {
        return screen(pages, width, HEIGHT, isRead);
    }

    private static HandbookScreen screen(
            List<HandbookPage> pages, int width, int height, Predicate<Identifier> isRead) {
        return screen(pages, width, height, isRead, id -> {}, new HandbookMemory());
    }

    private static HandbookScreen screen(
            List<HandbookPage> pages,
            int width,
            int height,
            Predicate<Identifier> isRead,
            Consumer<Identifier> onViewed,
            HandbookMemory memory) {
        HandbookScreen screen = new HandbookScreen(pages, isRead, onViewed, List.of(), memory);
        screen.init(width, height);
        return screen;
    }

    private static String spaced(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    /** {@code text} without its spaces: where a line breaks, one is not drawn. */
    private static String squeezed(String text) {
        return text.replaceAll("\\s+", "");
    }
}
