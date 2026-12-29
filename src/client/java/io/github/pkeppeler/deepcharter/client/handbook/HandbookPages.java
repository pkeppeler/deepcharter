package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.handbook.ControlSheet;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookParts;
import io.github.pkeppeler.deepcharter.handbook.HandbookVisibility;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;

/** Builds the pages of the handbook. Pure: the same chapters and progress always give the same pages. */
public final class HandbookPages {
    /** Paths on one pencil sheet: each row takes a box's height, so this many fit on the smallest sheet. */
    public static final int PENCILS_PER_PAGE = 2;

    private HandbookPages() {}

    /**
     * The cover, the issue slip, the Founder's letter, the contents, the chapters, the controls bound so far
     * ({@link ControlSheet}), and, once the first ore is sold, the end page and Appendix A. The book shows the chapters
     * the player may read and the one after them, classified: nothing further is bound or listed (#2202). A chapter has
     * one page for the texts whose step is done or whose thing is met ({@link HandbookChapter#pages}), whatever its
     * visibility, then its page of directives when it is one of those listed. How many sheets a page takes depends on
     * the window, so the screen works it out ({@link RunOn}).
     *
     * @param chapters  the chapters by id, in handbook order
     * @param completed the directives the player's charter has completed, and what it has met
     */
    public static List<HandbookPage> of(Map<Identifier, HandbookChapter> chapters, Set<Identifier> completed) {
        List<HandbookVisibility> visibility = HandbookVisibility.of(
                chapters.values().stream()
                        .map(chapter -> chapter.directives().stream()
                                .map(HandbookChapter.Entry::id)
                                .toList())
                        .toList(),
                completed);
        // The chapters in reach, and the next one, classified, so the book says there is more.
        int readable = (int) visibility.stream()
                .filter(seen -> seen != HandbookVisibility.CLASSIFIED)
                .count();
        int listed = Math.min(chapters.size(), readable + 1);
        List<HandbookPage> pages = new ArrayList<>();
        pages.add(new HandbookPage.Cover());
        pages.add(new HandbookPage.Slip());
        pages.add(new HandbookPage.Letter());
        pages.add(new HandbookPage.Contents(listed));
        int index = 0;
        for (Map.Entry<Identifier, HandbookChapter> chapter : chapters.entrySet()) {
            Set<Identifier> done = chapter.getValue().directives().stream()
                    .map(HandbookChapter.Entry::id)
                    .filter(completed::contains)
                    .collect(Collectors.toSet());
            List<Integer> texts = boundTexts(chapter.getKey(), chapter.getValue(), visibility.get(index), completed);
            if (!texts.isEmpty()) {
                pages.add(new HandbookPage.ChapterText(index + 1, chapter.getKey(), chapter.getValue(), texts));
            }
            if (index < listed) {
                pages.add(new HandbookPage.Chapter(
                        index + 1, chapter.getKey(), chapter.getValue(), visibility.get(index), done));
            }
            index++;
        }
        pages.add(new HandbookPage.Controls(Stream.of(ControlSheet.values())
                .filter(sheet -> sheet.isBound(completed))
                .toList()));
        if (HandbookParts.bindsContract(completed)) {
            pages.add(new HandbookPage.Appendix());
            pages.add(new HandbookPage.Contract(printed(HandbookParts::contractKey)));
        }
        return List.copyOf(pages);
    }

    /**
     * {@code pages} with the pencil sheets of {@code entries} bound in after the last chapter, before the end page: a sheet for each
     * {@link #PENCILS_PER_PAGE} paths. No paths, no sheet: the map continues in pencil only once a Note has drawn a path.
     */
    public static List<HandbookPage> withPencil(List<HandbookPage> pages, List<HandbookPage.PencilEntry> entries) {
        if (entries.isEmpty()) {
            return pages;
        }
        int sheets = (entries.size() + PENCILS_PER_PAGE - 1) / PENCILS_PER_PAGE;
        List<HandbookPage> bound = new ArrayList<>(pages);
        int end = 0;
        while (end < bound.size()
                && !(bound.get(end) instanceof HandbookPage.Appendix)
                && !(bound.get(end) instanceof HandbookPage.Controls)) {
            end++;
        }
        for (int part = 1; part <= sheets; part++) {
            bound.add(
                    end + part - 1,
                    new HandbookPage.Pencil(
                            part,
                            sheets,
                            entries.subList(
                                    (part - 1) * PENCILS_PER_PAGE, Math.min(entries.size(), part * PENCILS_PER_PAGE))));
        }
        return List.copyOf(bound);
    }

    /**
     * The texts of {@code chapter} in the book, of those the language file has: those whose step is done or whose thing
     * is met. A chapter that names no steps binds them all while it is open.
     */
    private static List<Integer> boundTexts(
            Identifier id, HandbookChapter chapter, HandbookVisibility visibility, Set<Identifier> completed) {
        int printed = printed(part -> HandbookParts.textKey(id, part));
        if (chapter.pages().isEmpty()) {
            return visibility == HandbookVisibility.FULL
                    ? IntStream.rangeClosed(1, printed).boxed().toList()
                    : List.of();
        }
        return HandbookParts.boundTexts(chapter, completed).stream()
                .filter(part -> part <= printed)
                .toList();
    }

    /** How many keys in a row, counted from 1, the language file has. */
    private static int printed(IntFunction<String> key) {
        int count = 0;
        while (Language.getInstance().has(key.apply(count + 1))) {
            count++;
        }
        return count;
    }
}
