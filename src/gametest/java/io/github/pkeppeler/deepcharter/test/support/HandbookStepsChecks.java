package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPages;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.handbook.QuestMapTuning;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout.Rect;
import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookVisibility;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The checks of #2788, that a chapter opens on its steps, which {@code HandbookPageFlowClientTest} runs in its world,
 * on the shipped chapters at both GUI sizes: what stands where on a chapter's first sheet, and what leads to it.
 */
public final class HandbookStepsChecks {
    private static final int HEIGHT = 240;
    private static final List<Integer> WIDTHS = List.of(427, 320);
    private static final int LEFT_MOUSE = 1;
    private static final int CHAPTERS = 7;
    /** A label whole only in a box as wide as the sheet. */
    private static final String LONG_LABEL =
            "Carry the long copper pipe from the yard to the old pump house by the gate.";

    private HandbookStepsChecks() {}

    /** Every check. Client thread. */
    public static void all(Minecraft client) {
        for (int width : WIDTHS) {
            aChapterOpensOnItsStepsWithItsTextUnderThem(client, width);
            everyStepIsWholeAndATickMovesNone(client, width);
            aTextIsUnderTheStepsAtEveryStage(client, width);
            noTextBoundLaterMovesTheSteps(client, width);
            noCardCoversTheStepsOrTheText(client, width);
            noStampTouchesTheLabelTheTitleOrTheCard(client, width);
            theChaptersOwnNoteEndsIt(client, width);
            aTabOpensTheSteps(client, width);
            theIntrosTabOpensTheContents(client, width);
            aContentsRowOpensTheSteps(client, width);
            theCardsLinkOpensTheStepsOwnText(client, width);
            theCoverLeadsToTheOpenChapter(client, width);
            aBookLeftOnItsStepsOpensOnThem(client, width);
            aClassifiedChaptersTextStandsUnderItsBars(client, width);
            noStampStandsBetweenTheStepsAndAText(client, width);
        }
        anArrowJoinsEachStepToTheNext(client);
    }

    private static void aChapterOpensOnItsStepsWithItsTextUnderThem(Minecraft client, int width) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        HandbookScreen screen = screen(pages, width, new HandbookMemory());
        for (int number = 1; number <= CHAPTERS; number++) {
            HandbookPage.Chapter chapter = chapter(pages, number);
            HandbookSheets.open(screen, pages.indexOf(chapter));
            String where = at(width, number);
            List<Drawn> drawn = DrawnText.of(screen);
            int stepsEnd = steps(drawn).stream()
                    .mapToInt(step -> step.box().bottom())
                    .max()
                    .orElseThrow(() -> new AssertionError("no steps: " + drawn));
            require(
                    steps(drawn).size() == chapter.chapter().directives().size(),
                    where + " shows each of its steps: " + drawn);
            String first = HandbookScreen.chapterText(
                            chapter.id(), chapter.parts().getFirst())
                    .getString();
            Drawn text = drawn.stream()
                    .filter(line -> line.text().length() > 10 && first.startsWith(line.text()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(where + " has its text on the sheet: " + drawn));
            require(text.box().y() > stepsEnd, where + " has its text under its steps: " + text);
        }
    }

    /** Every label on the sheet in full, none cut with dots, in a book with nothing done and in one with all done. */
    private static void everyStepIsWholeAndATickMovesNone(Minecraft client, int width) {
        Map<Identifier, HandbookChapter> chapters = ShippedHandbook.chapters(client);
        for (int number = 1; number <= CHAPTERS; number++) {
            Set<Identifier> before = stepsBefore(chapters, number);
            Set<List<Box>> places = new HashSet<>();
            for (Set<Identifier> done : List.of(before, ShippedHandbook.everything(client))) {
                List<HandbookPage> pages = HandbookPages.of(chapters, done);
                HandbookScreen screen = screen(pages, width, new HandbookMemory());
                HandbookPage.Chapter chapter = chapter(pages, number);
                HandbookSheets.open(screen, pages.indexOf(chapter));
                String sheet = squeezed(HandbookSheets.text(screen));
                for (HandbookChapter.Entry step : chapter.chapter().directives()) {
                    String mark = chapter.completed().contains(step.id()) ? "done" : "open";
                    String label = Component.translatable("deepcharter.handbook.chapter.directive." + mark, step.text())
                            .getString();
                    require(sheet.contains(squeezed(label)), at(width, number) + " shows '" + label + "': " + sheet);
                }
                places.add(corners(DrawnText.of(screen)));
            }
            require(places.size() == 1, at(width, number) + ": its steps move as they are done: " + places);
        }
    }

    /**
     * As a crew goes through the steps in order, with what it can meet met last or first: whatever has a text in the
     * book has its first under the steps, and the chapter's own note is on a sheet with a text or the steps.
     */
    private static void aTextIsUnderTheStepsAtEveryStage(Minecraft client, int width) {
        Map<Identifier, HandbookChapter> chapters = ShippedHandbook.chapters(client);
        List<Identifier> steps = chapters.values().stream()
                .flatMap(chapter -> chapter.directives().stream().map(HandbookChapter.Entry::id))
                .toList();
        List<Identifier> met = chapters.values().stream()
                .flatMap(chapter -> chapter.pages().stream())
                .filter(event -> !steps.contains(event))
                .distinct()
                .toList();
        Set<String> missing = new LinkedHashSet<>();
        for (boolean metFirst : new boolean[] {true, false}) {
            Set<Identifier> done = new HashSet<>();
            List<Identifier> order = Stream.concat((metFirst ? met : steps).stream(), (metFirst ? steps : met).stream())
                    .toList();
            for (Identifier event : order) {
                done.add(event);
                List<HandbookPage> pages = HandbookPages.of(chapters, done);
                HandbookScreen screen = screen(pages, width, new HandbookMemory());
                for (HandbookPage page : pages) {
                    if (page instanceof HandbookPage.Chapter chapter
                            && !chapter.parts().isEmpty()) {
                        HandbookSheets.open(screen, pages.indexOf(page));
                        String first = squeezed(HandbookScreen.chapterText(
                                        chapter.id(), chapter.parts().getFirst())
                                .getString());
                        if (!squeezed(HandbookSheets.text(screen)).contains(first)) {
                            missing.add(at(width, chapter.number()) + " (" + chapter.visibility() + ") has text "
                                    + chapter.parts().getFirst() + " on a later sheet");
                        }
                        while (HandbookSheets.next(screen) && screen.page() == pages.indexOf(page)) {
                            if (DrawnText.of(screen).stream().noneMatch(line -> isOfAText(chapter, line))) {
                                missing.add(at(width, chapter.number()) + " has a sheet of its note alone");
                            }
                        }
                    }
                }
            }
        }
        require(missing.isEmpty(), "chapters that open with no text, or end with none: " + missing);
    }

    /** With no text bound, with each one alone and with all, the steps stand where they stood. */
    private static void noTextBoundLaterMovesTheSteps(Minecraft client, int width) {
        for (int number = 1; number <= CHAPTERS; number++) {
            HandbookPage.Chapter full = chapter(ShippedHandbook.everyChapterFull(client), number);
            List<List<Integer>> bound = new ArrayList<>(List.of(List.of(), full.parts()));
            full.parts().forEach(part -> bound.add(List.of(part)));
            Set<List<Box>> places = new HashSet<>();
            for (List<Integer> parts : bound) {
                HandbookPage.Chapter page = new HandbookPage.Chapter(
                        number, full.id(), full.chapter(), HandbookVisibility.FULL, full.completed(), parts);
                HandbookScreen screen = screen(List.of(page), width, new HandbookMemory());
                places.add(corners(DrawnText.of(screen)));
            }
            require(places.size() == 1, at(width, number) + ": its steps move with its texts: " + places);
        }
    }

    /** Whichever step is picked, its card ends above the steps, and they and the texts stay where they are. */
    private static void noCardCoversTheStepsOrTheText(Minecraft client, int width) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        HandbookScreen screen = screen(pages, width, new HandbookMemory());
        for (int number = 1; number <= CHAPTERS; number++) {
            HandbookSheets.open(screen, pages.indexOf(chapter(pages, number)));
            Set<List<Drawn>> under = new HashSet<>();
            for (Drawn step : steps(DrawnText.of(screen))) {
                click(screen, step.box());
                Rect card = screen.indexCardBox(number);
                List<Drawn> drawn = DrawnText.of(screen);
                int top = steps(drawn).stream()
                        .mapToInt(line -> line.box().y())
                        .min()
                        .orElseThrow();
                require(
                        card.bottom() < top,
                        at(width, number) + ": the card " + card + " ends above the steps, " + top);
                under.add(drawn.stream().filter(line -> line.box().y() >= top).toList());
            }
            require(under.size() == 1, at(width, number) + ": picking a step moves what is under the card: " + under);
        }
    }

    private static void noStampTouchesTheLabelTheTitleOrTheCard(Minecraft client, int width) {
        Map<Identifier, HandbookChapter> chapters = ShippedHandbook.chapters(client);
        for (int number = 1; number <= CHAPTERS; number++) {
            stampIsClear(HandbookPages.of(chapters, ShippedHandbook.everything(client)), width, number, "complete");
            if (number > 1) {
                stampIsClear(HandbookPages.of(chapters, stepsBefore(chapters, number - 1)), width, number, "coming");
            }
        }
    }

    private static void stampIsClear(List<HandbookPage> pages, int width, int number, String kind) {
        HandbookScreen screen = screen(pages, width, new HandbookMemory());
        HandbookPage.Chapter chapter = chapter(pages, number);
        HandbookSheets.open(screen, pages.indexOf(chapter));
        List<Drawn> drawn = DrawnText.of(screen);
        String stamp = Component.translatable("deepcharter.handbook.chapter.stamp." + kind)
                .getString();
        Drawn mark = drawn.stream()
                .filter(line -> line.text().equals(stamp))
                .findFirst()
                .orElseThrow(() -> new AssertionError(at(width, number) + " is stamped " + stamp + ": " + drawn));
        // The double frame stands 5 px out from the letters across and 3 up and down.
        Box frame = new Box(
                mark.box().x() - 5,
                mark.box().y() - 3,
                mark.box().width() + 10,
                mark.box().height() + 6);
        for (Drawn line : drawn) {
            require(
                    line == mark || !ClientChecks.overlaps(frame, line.box()),
                    at(width, number) + ": the stamp at " + frame + " lies over " + line);
        }
        if (chapter.visibility() == HandbookVisibility.FULL) {
            require(
                    frame.right() <= screen.indexCardBox(number).x(),
                    at(width, number) + ": the stamp at " + frame + " ends left of the card");
        }
    }

    /** The chapter's own margin note is drawn whole, once, on its last sheet, over nothing. */
    private static void theChaptersOwnNoteEndsIt(Minecraft client, int width) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        HandbookScreen screen = screen(pages, width, new HandbookMemory());
        for (int number = 1; number <= CHAPTERS; number++) {
            HandbookPage.Chapter chapter = chapter(pages, number);
            int page = pages.indexOf(chapter);
            String note = squeezed(Component.translatable(HandbookScreen.marginKey(chapter.id()))
                    .getString());
            HandbookSheets.open(screen, page);
            String before = "";
            String sheet = squeezed(HandbookSheets.text(screen));
            List<Drawn> drawn = DrawnText.of(screen);
            while (HandbookSheets.next(screen) && screen.page() == page) {
                before += sheet;
                sheet = squeezed(HandbookSheets.text(screen));
                drawn = DrawnText.of(screen);
            }
            require(
                    !before.contains(note) && sheet.contains(note),
                    at(width, number) + " ends with its note: " + sheet);
            require(
                    drawn.stream().anyMatch(line -> isOfAText(chapter, line)),
                    at(width, number) + "'s note is not alone on its sheet: " + sheet);
            List<Drawn> lines = drawn.stream()
                    .filter(line -> line.text().length() > 3 && note.contains(squeezed(line.text())))
                    .toList();
            for (Drawn line : lines) {
                for (Drawn other : drawn) {
                    require(
                            line == other || !ClientChecks.overlaps(line.box(), other.box()),
                            at(width, number) + ": its note lies over " + other);
                }
            }
        }
    }

    /** From a later sheet of the same chapter and from another page, a chapter's tab opens the sheet with its steps. */
    private static void aTabOpensTheSteps(Minecraft client, int width) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        HandbookScreen screen = screen(pages, width, new HandbookMemory());
        for (int number = 1; number <= CHAPTERS; number++) {
            int page = pages.indexOf(chapter(pages, number));
            HandbookSheets.open(screen, page);
            int steps = HandbookSheets.number(screen);
            HandbookSheets.next(screen);
            for (int from : new int[] {screen.page(), 0}) {
                if (from != screen.page()) {
                    HandbookSheets.open(screen, from);
                }
                AbstractWidget tab = widget(screen, Integer.toString(number));
                click(screen, new Box(tab.getX() + 2, tab.getY() + 2, 1, 1));
                HandbookSheets.settle(screen);
                require(
                        HandbookSheets.number(screen) == steps
                                && !steps(DrawnText.of(screen)).isEmpty(),
                        at(width, number) + ": its tab opens sheet " + steps + " with the steps, got "
                                + HandbookSheets.text(screen));
            }
        }
    }

    /** From any chapter, whose Next on the cover would only lead back to it. */
    private static void theIntrosTabOpensTheContents(Minecraft client, int width) {
        List<HandbookPage> pages =
                HandbookPages.of(ShippedHandbook.chapters(client), stepsBefore(ShippedHandbook.chapters(client), 5));
        HandbookScreen screen = screen(pages, width, new HandbookMemory());
        for (HandbookPage page : pages) {
            if (page instanceof HandbookPage.Chapter chapter) {
                HandbookSheets.open(screen, pages.indexOf(page));
                AbstractWidget tab = widget(screen, "i");
                click(screen, new Box(tab.getX() + 2, tab.getY() + 2, 1, 1));
                HandbookSheets.settle(screen);
                require(
                        pages.get(screen.page()) instanceof HandbookPage.Contents && screen.section() == 0,
                        at(width, chapter.number()) + ": the i tab opens the contents, got "
                                + HandbookSheets.text(screen));
            }
        }
    }

    private static void aContentsRowOpensTheSteps(Minecraft client, int width) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        HandbookPage.Contents contents = pages.stream()
                .filter(HandbookPage.Contents.class::isInstance)
                .map(HandbookPage.Contents.class::cast)
                .findFirst()
                .orElseThrow();
        for (boolean read : new boolean[] {true, false}) {
            HandbookScreen screen = new HandbookScreen(pages, id -> read, id -> {}, List.of(), new HandbookMemory());
            screen.init(width, HEIGHT);
            for (int number = 1; number <= CHAPTERS; number++) {
                HandbookSheets.open(screen, pages.indexOf(contents));
                HandbookScreen.ContentsEntry row =
                        screen.contentsEntries(contents, 0).get(number - 1);
                click(screen, new Box(row.left() + 2, row.top() + 2, 1, 1));
                HandbookSheets.settle(screen);
                require(
                        screen.page() == pages.indexOf(chapter(pages, number))
                                && !steps(DrawnText.of(screen)).isEmpty(),
                        at(width, number) + ": its row opens its steps, got " + HandbookSheets.text(screen));
            }
        }
    }

    /**
     * The card of a step whose own text stands on a later sheet names that sheet and opens it. No other card has a
     * link: the text is under the steps, or the step has none.
     */
    private static void theCardsLinkOpensTheStepsOwnText(Minecraft client, int width) {
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        HandbookScreen screen = screen(pages, width, new HandbookMemory());
        String anyLink = Component.translatable("deepcharter.handbook.quest.see_page", "")
                .getString()
                .strip();
        int links = 0;
        for (int number = 1; number <= CHAPTERS; number++) {
            HandbookPage.Chapter chapter = chapter(pages, number);
            List<HandbookChapter.Entry> steps = chapter.chapter().directives();
            for (int index = 0; index < steps.size(); index++) {
                HandbookSheets.open(screen, pages.indexOf(chapter));
                click(screen, steps(DrawnText.of(screen)).get(index).box());
                String where =
                        at(width, number) + ", '" + steps.get(index).text().getString() + "'";
                int own = chapter.chapter().pages().indexOf(steps.get(index).id()) + 1;
                String text = own == 0
                        ? ""
                        : squeezed(HandbookScreen.chapterText(chapter.id(), own).getString())
                                .substring(0, 20);
                boolean elsewhere =
                        own > 0 && !squeezed(HandbookSheets.text(screen)).contains(text);
                List<Drawn> link = DrawnText.of(screen).stream()
                        .filter(line -> line.text().startsWith(anyLink))
                        .toList();
                require(link.size() == (elsewhere ? 1 : 0), where + " has a link only to another sheet: " + link);
                if (!elsewhere) {
                    continue;
                }
                links++;
                click(screen, link.getFirst().box());
                HandbookSheets.settle(screen);
                require(
                        squeezed(HandbookSheets.text(screen)).contains(text)
                                && link.getFirst().text().endsWith(" " + HandbookSheets.number(screen)),
                        where + ": " + link.getFirst().text() + " opens its text, got " + HandbookSheets.text(screen));
            }
        }
        require(links > 0, "setup: at " + width + " some step's text stands on a later sheet");
    }

    /**
     * One press on the cover, Next or the right arrow, opens the chapter the player is on at its steps, whichever it
     * is. Back from there goes through the contents, the letter and the slip.
     */
    private static void theCoverLeadsToTheOpenChapter(Minecraft client, int width) {
        Map<Identifier, HandbookChapter> chapters = ShippedHandbook.chapters(client);
        for (int number : new int[] {1, 4}) {
            List<HandbookPage> pages = HandbookPages.of(chapters, stepsBefore(chapters, number));
            for (boolean key : new boolean[] {true, false}) {
                HandbookScreen screen = screen(pages, width, new HandbookMemory());
                require(pages.get(screen.page()) instanceof HandbookPage.Cover, "a first opening is at the cover");
                if (key) {
                    screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0));
                } else {
                    AbstractWidget next = widget(
                            screen,
                            Component.translatable("deepcharter.handbook.screen.next")
                                    .getString());
                    click(screen, new Box(next.getX() + 2, next.getY() + 2, 1, 1));
                }
                HandbookSheets.settle(screen);
                require(
                        screen.page() == pages.indexOf(chapter(pages, number))
                                && !steps(DrawnText.of(screen)).isEmpty(),
                        at(width, number) + " is one press from the cover, got " + HandbookSheets.text(screen));
                if (number == 1) {
                    for (Class<?> kind : List.of(
                            HandbookPage.Contents.class,
                            HandbookPage.Letter.class,
                            HandbookPage.Slip.class,
                            HandbookPage.Cover.class)) {
                        screen.keyPressed(new KeyEvent(InputConstants.KEY_LEFT, 0, 0));
                        HandbookSheets.settle(screen);
                        require(kind.isInstance(pages.get(screen.page())), "Back goes on to the " + kind);
                    }
                }
            }
        }
        HandbookScreen all = screen(ShippedHandbook.everyChapterFull(client), width, new HandbookMemory());
        HandbookSheets.next(all);
        require(all.page() == 1, "with every chapter done the cover turns to the slip, got page " + all.page());
    }

    /**
     * Chapter 5 is left on its steps, and its first text is bound meanwhile, or the window is resized: the book is
     * still on the steps.
     */
    private static void aBookLeftOnItsStepsOpensOnThem(Minecraft client, int width) {
        Map<Identifier, HandbookChapter> chapters = ShippedHandbook.chapters(client);
        Set<Identifier> all = ShippedHandbook.everything(client);
        Set<Identifier> before = new HashSet<>(all);
        before.remove(List.copyOf(chapters.values()).get(4).pages().getFirst());
        HandbookMemory memory = new HandbookMemory();
        List<HandbookPage> held = HandbookPages.of(chapters, before);
        HandbookScreen open = screen(held, width, memory);
        HandbookSheets.open(open, held.indexOf(chapter(held, 5)));
        String steps = HandbookSheets.text(open);
        open.init(width, 140);
        require(!steps(DrawnText.of(open)).isEmpty(), "in a short window the book stays on the steps");
        open.init(width, HEIGHT);
        require(HandbookSheets.text(open).equals(steps), "and back in the first one nothing has moved");
        List<HandbookPage> full = HandbookPages.of(chapters, all);
        HandbookScreen again = screen(full, width, memory);
        require(
                again.page() == full.indexOf(chapter(full, 5))
                        && !steps(DrawnText.of(again)).isEmpty(),
                "with a text more the book opens on the steps: " + HandbookSheets.text(again));
    }

    /** Signing on binds a text of chapter 3, still classified: it stands under the bars, on the one sheet. */
    private static void aClassifiedChaptersTextStandsUnderItsBars(Minecraft client, int width) {
        List<HandbookPage> pages = ShippedHandbook.signedOn(client);
        HandbookPage.Chapter chapter = chapter(pages, 3);
        require(
                chapter.visibility() == HandbookVisibility.CLASSIFIED
                        && !chapter.parts().isEmpty(),
                "setup: chapter 3 is classified and has a text");
        HandbookScreen screen = screen(pages, width, new HandbookMemory());
        HandbookSheets.open(screen, pages.indexOf(chapter));
        String sheet = squeezed(HandbookSheets.text(screen));
        int why = sheet.indexOf(squeezed(Component.translatable("deepcharter.handbook.chapter.classified")
                .getString()));
        int text = sheet.indexOf(squeezed(
                HandbookScreen.chapterText(chapter.id(), chapter.parts().getFirst())
                        .getString()));
        require(why >= 0 && text > why, at(width, 3) + " says why, then has its text: " + sheet);
        List<Drawn> drawn = DrawnText.of(screen);
        String first = HandbookScreen.chapterText(
                        chapter.id(), chapter.parts().getFirst())
                .getString();
        int textTop = drawn.stream()
                .filter(line -> line.text().length() > 10 && first.startsWith(line.text()))
                .findFirst()
                .orElseThrow()
                .box()
                .y();
        int noteEnd = drawn.stream()
                .map(Drawn::box)
                .filter(box -> box.x() == drawn.getFirst().box().x() && box.y() < textTop)
                .mapToInt(Box::bottom)
                .max()
                .orElseThrow();
        int ink = Colors.opaque(HandbookScreenTuning.current().inkColor());
        require(
                DrawnText.frame(screen, -1, -1).fills().stream()
                        .anyMatch(fill -> fill.color() == ink
                                && fill.box().height() == 1
                                && fill.box().y() >= noteEnd
                                && fill.box().bottom() < textTop),
                at(width, 3) + " has a rule between its notice, which ends at " + noteEnd + ", and its text at "
                        + textTop);
        for (HandbookChapter.Entry step : chapter.chapter().directives()) {
            require(!sheet.contains(squeezed(step.text().getString())), at(width, 3) + " names no step: " + sheet);
        }
    }

    private static boolean isOfAText(HandbookPage.Chapter chapter, Drawn line) {
        return line.text().length() > 10
                && chapter.parts().stream()
                        .anyMatch(part -> HandbookScreen.chapterText(chapter.id(), part)
                                .getString()
                                .contains(line.text()));
    }

    /** Where each step's text starts. */
    private static List<Box> corners(List<Drawn> drawn) {
        return steps(drawn).stream()
                .map(step -> new Box(step.box().x(), step.box().y(), 0, 0))
                .toList();
    }

    /** The bars of the chapters ahead stay, but carry their stamp only where no text follows them. */
    private static void noStampStandsBetweenTheStepsAndAText(Minecraft client, int width) {
        List<HandbookPage> pages = ShippedHandbook.signedOn(client);
        HandbookScreen screen = screen(pages, width, new HandbookMemory());
        String stamp = Component.translatable("deepcharter.handbook.chapter.stamp.classified")
                .getString();
        int black = HandbookScreenTuning.current().redactionColor();
        for (int number : new int[] {1, 2}) {
            HandbookPage.Chapter chapter = chapter(pages, number);
            HandbookSheets.open(screen, pages.indexOf(chapter));
            require(
                    DrawnText.frame(screen, -1, -1).fills().stream().anyMatch(fill -> fill.color() == black),
                    at(width, number) + " has the bars of the chapters ahead");
            require(
                    HandbookSheets.text(screen).contains(stamp)
                            == chapter.parts().isEmpty(),
                    at(width, number) + " is stamped only with no text: " + HandbookSheets.text(screen));
        }
    }

    /**
     * In rows of three, two and one, every step but the first has one arrow into it, and its line comes from the step
     * before it. The books are finished ones, so that no pen loop or bar is drawn in the same ink.
     */
    private static void anArrowJoinsEachStepToTheNext(Minecraft client) {
        Set<Integer> columns = new HashSet<>();
        for (int width : WIDTHS) {
            for (HandbookPage page : ShippedHandbook.everyChapterFull(client)) {
                if (page instanceof HandbookPage.Chapter chapter) {
                    columns.add(arrowsFollowTheSteps(chapter, width));
                }
            }
            // Five steps with the long label in rows of one are too tall: they take the rows that cut it least.
            for (Labels labels : List.of(
                    new Labels(5, "Carry the pipe to the old pump house.", 2),
                    new Labels(3, LONG_LABEL, 1),
                    new Labels(5, LONG_LABEL, 2))) {
                List<HandbookChapter.Entry> steps = IntStream.rangeClosed(1, labels.steps())
                        .mapToObj(step -> new HandbookChapter.Entry(
                                Identifier.fromNamespaceAndPath("deepcharter", "handbook/test/arrow" + step),
                                Component.literal(labels.label()),
                                List.of()))
                        .toList();
                int inARow = arrowsFollowTheSteps(
                        new HandbookPage.Chapter(
                                1,
                                Identifier.fromNamespaceAndPath("deepcharter", "arrows"),
                                new HandbookChapter(1, Component.literal("Arrows"), steps),
                                HandbookVisibility.FULL,
                                steps.stream().map(HandbookChapter.Entry::id).collect(Collectors.toSet()),
                                List.of()),
                        width);
                require(inARow == labels.columns(), "at " + width + ", " + labels + " got rows of " + inARow);
                columns.add(inARow);
            }
        }
        require(columns.containsAll(Set.of(1, 2, 3)), "setup: rows of one, two and three steps, got " + columns);
    }

    /** Checks the arrows of {@code chapter}, and returns how many of its steps stand in the first row. */
    private static int arrowsFollowTheSteps(HandbookPage.Chapter chapter, int width) {
        HandbookScreen screen = screen(List.of(chapter), width, new HandbookMemory());
        int ink = Colors.opaque(HandbookScreenTuning.current().inkColor());
        List<Box> fills = DrawnText.frame(screen, -1, -1).fills().stream()
                .filter(fill -> fill.color() == ink)
                .map(DrawnText.Fill::box)
                .toList();
        int height = QuestMapTuning.current().stepHeight();
        // A step's box is the only pair of level lines, one above the other, a box apart.
        List<Box> boxes = fills.stream()
                .filter(top -> top.height() == 1
                        && top.width() > height
                        && fills.contains(new Box(top.x(), top.y() + height - 1, top.width(), 1)))
                .map(top -> new Box(top.x(), top.y(), top.width(), height))
                .toList();
        String where = at(width, chapter.number());
        require(boxes.size() == chapter.chapter().directives().size(), where + " has a box for each step: " + boxes);
        Set<Pixel> lines = new HashSet<>();
        for (Box fill : fills) {
            for (int x = fill.x(); x < fill.right(); x++) {
                for (int y = fill.y(); y < fill.bottom(); y++) {
                    Pixel pixel = new Pixel(x, y);
                    if (boxes.stream().noneMatch(pixel::isIn)) {
                        lines.add(pixel);
                    }
                }
            }
        }
        for (int step = 0; step < boxes.size(); step++) {
            Box box = boxes.get(step);
            List<Pixel> tips = Stream.of(new Pixel(box.x() - 1, middleY(box)), new Pixel(middleX(box), box.y() - 1))
                    .filter(lines::contains)
                    .toList();
            require(
                    tips.size() == (step == 0 ? 0 : 1),
                    where + ", step " + (step + 1) + " has one arrow in, the first none: " + tips);
            if (step == 0) {
                continue;
            }
            headIsClear(lines, tips.getFirst(), tips.getFirst().x() < box.x(), where + ", step " + (step + 1));
            Set<Pixel> line = joined(lines, tips.getFirst());
            List<Integer> from = IntStream.range(0, boxes.size())
                    .filter(other -> line.contains(new Pixel(boxes.get(other).right(), middleY(boxes.get(other))))
                            || line.contains(new Pixel(
                                    middleX(boxes.get(other)), boxes.get(other).bottom())))
                    .boxed()
                    .toList();
            require(
                    from.equals(List.of(step - 1)),
                    where + ": the arrow into step " + (step + 1) + " comes from the step before it, came from "
                            + from.stream().map(other -> other + 1).toList());
        }
        return (int)
                boxes.stream().filter(box -> box.y() == boxes.getFirst().y()).count();
    }

    /** Both barbs run back from {@code tip}, and nothing beside them makes them part of a line. */
    private static void headIsClear(Set<Pixel> lines, Pixel tip, boolean pointsRight, String where) {
        for (int back = 1; back <= QuestMapTuning.current().arrowHeadSize(); back++) {
            for (int side : new int[] {-1, 1}) {
                int out = side * back;
                Pixel barb = pointsRight
                        ? new Pixel(tip.x() - back, tip.y() + out)
                        : new Pixel(tip.x() + out, tip.y() - back);
                Pixel beyond = pointsRight
                        ? new Pixel(barb.x(), barb.y() + side)
                        : new Pixel(barb.x() + side, barb.y());
                require(
                        lines.contains(barb) && !lines.contains(beyond),
                        where + ": the arrow in has its head at " + tip + ", a clear barb at " + barb);
            }
        }
    }

    private static int middleX(Box box) {
        return box.x() + box.width() / 2;
    }

    private static int middleY(Box box) {
        return box.y() + box.height() / 2;
    }

    /** The pixels of {@code lines} joined to {@code start}, corners included. */
    private static Set<Pixel> joined(Set<Pixel> lines, Pixel start) {
        Set<Pixel> joined = new HashSet<>(Set.of(start));
        Deque<Pixel> open = new ArrayDeque<>(joined);
        while (!open.isEmpty()) {
            Pixel at = open.remove();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    Pixel next = new Pixel(at.x() + dx, at.y() + dy);
                    if (lines.contains(next) && joined.add(next)) {
                        open.add(next);
                    }
                }
            }
        }
        return joined;
    }

    /** Steps with one label, and how many should stand in a row. */
    private record Labels(int steps, String label, int columns) {}

    private record Pixel(int x, int y) {
        boolean isIn(Box box) {
            return x >= box.x() && x < box.right() && y >= box.y() && y < box.bottom();
        }
    }

    /** The first line of each step's box: only they start with a check box. */
    private static List<Drawn> steps(List<Drawn> drawn) {
        return drawn.stream()
                .filter(line -> Stream.of("done", "open")
                        .map(mark -> Component.translatable("deepcharter.handbook.chapter.directive." + mark, "")
                                .getString()
                                .strip())
                        .anyMatch(line.text()::startsWith))
                .toList();
    }

    /** Every step of the chapters before {@code number}, so that it is the one the player is on. */
    private static Set<Identifier> stepsBefore(Map<Identifier, HandbookChapter> chapters, int number) {
        Set<Identifier> done = new HashSet<>();
        chapters.values().stream()
                .limit(number - 1L)
                .forEach(chapter -> chapter.directives().forEach(step -> done.add(step.id())));
        return done;
    }

    private static HandbookPage.Chapter chapter(List<HandbookPage> pages, int number) {
        return pages.stream()
                .filter(HandbookPage.Chapter.class::isInstance)
                .map(HandbookPage.Chapter.class::cast)
                .filter(chapter -> chapter.number() == number)
                .findFirst()
                .orElseThrow(() -> new AssertionError("the book has no chapter " + number));
    }

    private static AbstractWidget widget(HandbookScreen screen, String label) {
        return screen.children().stream()
                .filter(AbstractWidget.class::isInstance)
                .map(AbstractWidget.class::cast)
                .filter(widget ->
                        widget.visible && widget.getMessage().getString().equals(label))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no button '" + label + "'"));
    }

    private static void click(HandbookScreen screen, Box box) {
        require(
                screen.mouseClicked(
                        new MouseButtonEvent(box.x() + 1, box.y() + 1, new MouseButtonInfo(LEFT_MOUSE, 0)), false),
                "the click at " + box + " is taken");
    }

    private static HandbookScreen screen(List<HandbookPage> pages, int width, HandbookMemory memory) {
        HandbookScreen screen = new HandbookScreen(pages, id -> true, id -> {}, List.of(), memory);
        screen.init(width, HEIGHT);
        return screen;
    }

    private static String at(int width, int number) {
        return "at " + width + " x " + HEIGHT + ", chapter " + number;
    }

    /** {@code text} without its spaces: where a line breaks, one is not drawn. */
    private static String squeezed(String text) {
        return text.replaceAll("\\s+", "");
    }
}
