package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.handbook.ControlSheet;
import io.github.pkeppeler.deepcharter.handbook.HandbookParts;
import io.github.pkeppeler.deepcharter.handbook.Revisions;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import net.minecraft.resources.Identifier;

/**
 * Which parts of an open book the player has read (#2767). Each part has a read mark, and a margin note that a revision
 * changed has one too. The sheet a part ends on reads it, so a part that runs over
 * two sheets is read once the second is open.
 */
final class PartMarks {
    /** The read marks of each part of each page, by page index and place on the page. */
    private final List<List<List<Identifier>>> marks;

    private final List<HandbookPage> pages;
    private final Predicate<Identifier> isRead;
    private final Consumer<Identifier> onViewed;
    private final Set<Identifier> reported = new HashSet<>();
    /**
     * The marks not read when the book opened that show where their part stands: on a page opened before, or on one that
     * has no row in the contents to say NEW.
     */
    private final Set<Identifier> fresh = new HashSet<>();

    PartMarks(List<HandbookPage> pages, int revision, Predicate<Identifier> isRead, Consumer<Identifier> onViewed) {
        this.pages = pages;
        this.isRead = isRead;
        this.onViewed = onViewed;
        this.marks = pages.stream()
                .map(page -> keys(page).stream()
                        .map(key -> recorded(page) ? marksOf(key, revision) : List.<Identifier>of())
                        .toList())
                .toList();
        for (int page = 0; page < pages.size(); page++) {
            if (isOpened(page) || !hasRow(pages.get(page), pages)) {
                marks.get(page).stream()
                        .flatMap(List::stream)
                        .filter(isRead.negate())
                        .forEach(fresh::add);
            }
        }
    }

    /** Whether the player has had page {@code page} open: they have read a part of it, or seen the chapter's steps. */
    boolean isOpened(int page) {
        return (pages.get(page) instanceof HandbookPage.Chapter chapter && isRead.test(chapter.id()))
                || marks.get(page).stream()
                        .flatMap(List::stream)
                        .anyMatch(mark -> isRead.test(mark) || reported.contains(mark));
    }

    /** Whether the contents list {@code page}: a chapter further on than the next has texts but no row yet. */
    private static boolean hasRow(HandbookPage page, List<HandbookPage> pages) {
        return !(page instanceof HandbookPage.Chapter text)
                || pages.stream()
                        .anyMatch(other -> other instanceof HandbookPage.Contents contents
                                && text.number() <= contents.chapters());
    }

    /** The lang keys of the parts of {@code page}, in order: none on a page that does not run on. */
    static List<String> keys(HandbookPage page) {
        return switch (page) {
            case HandbookPage.Chapter text ->
                text.parts().stream()
                        .map(part -> HandbookParts.textKey(text.id(), part))
                        .toList();
            case HandbookPage.Controls controls ->
                controls.sheets().stream().map(ControlSheet::titleKey).toList();
            case HandbookPage.Contract contract ->
                IntStream.rangeClosed(1, contract.parts())
                        .mapToObj(HandbookParts::contractKey)
                        .toList();
            default -> List.of();
        };
    }

    /** Whether the server keeps marks for the parts of {@code page}: not for a chapter that names no steps. */
    private static boolean recorded(HandbookPage page) {
        return !(page instanceof HandbookPage.Chapter text)
                || !text.chapter().pages().isEmpty();
    }

    private static List<Identifier> marksOf(String key, int revision) {
        List<Identifier> marks = new ArrayList<>(List.of(Revisions.passage(RevisedText.key(key, revision))));
        String margin = key + ".margin";
        String revised = RevisedText.key(margin, revision);
        if (!revised.equals(margin)) {
            marks.add(Revisions.passage(revised));
        }
        return marks;
    }

    /** Whether page {@code page} has a part the player has not opened. */
    boolean unread(int page) {
        return firstUnread(page) >= 0;
    }

    /** The first part of page {@code page} the player has not opened, or -1. */
    int firstUnread(int page) {
        List<List<Identifier>> parts = marks.get(page);
        for (int part = 0; part < parts.size(); part++) {
            if (parts.get(part).stream().anyMatch(mark -> !isRead.test(mark) && !reported.contains(mark))) {
                return part;
            }
        }
        return -1;
    }

    /**
     * Whether part {@code part} of page {@code page} is marked NEW where it stands: it was unread when the book opened,
     * and its page was not. A page nobody has opened is NEW as a whole, which its contents row says; without a row its
     * parts say it.
     */
    boolean isMarked(int page, int part) {
        return marks.get(page).get(part).stream().anyMatch(fresh::contains);
    }

    /** Reports part {@code part} of page {@code page} as viewed, once, if it is not read yet. */
    void view(int page, int part) {
        for (Identifier mark : marks.get(page).get(part)) {
            if (!isRead.test(mark) && reported.add(mark)) {
                onViewed.accept(mark);
            }
        }
    }
}
