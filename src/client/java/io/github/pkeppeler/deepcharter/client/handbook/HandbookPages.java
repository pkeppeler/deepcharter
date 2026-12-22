package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookVisibility;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;

/** Builds the pages of the handbook. Pure: the same chapters and progress always give the same pages. */
public final class HandbookPages {
    /**
     * Chapters listed on one contents page. Each entry takes one line, so this many fit on the smallest sheet:
     * three entries, a
     * heading and the buttons.
     */
    public static final int CONTENTS_PER_PAGE = 3;

    /** Paths on one pencil sheet: each row takes a box's height, so this many fit on the smallest sheet. */
    public static final int PENCILS_PER_PAGE = 2;

    private HandbookPages() {}

    /**
     * The cover, the issue slip, the Founder's letter, the contents (one page for each {@link #CONTENTS_PER_PAGE}
     * chapters), the controls pages ({@link HandbookControls}), the pages of each chapter, the end page, then the pages
     * of Appendix A. A chapter the player may read in full has a page for each text key the language file holds for it
     * ({@link HandbookScreen#textKey}) whose step is done ({@link HandbookChapter#pages}), then a page for each sheet
     * of controls {@link HandbookControls} binds into it, then its page of directives; any other chapter has its
     * page of directives only. Appendix A has a page for each
     * key of {@link HandbookScreen#contractKey}.
     *
     * @param chapters  the chapters by id, in handbook order
     * @param completed the directives the player's charter has completed
     */
    public static List<HandbookPage> of(Map<Identifier, HandbookChapter> chapters, Set<Identifier> completed) {
        List<HandbookVisibility> visibility = HandbookVisibility.of(
                chapters.values().stream()
                        .map(chapter -> chapter.directives().stream()
                                .map(HandbookChapter.Entry::id)
                                .toList())
                        .toList(),
                completed);
        List<HandbookPage> pages = new ArrayList<>();
        pages.add(new HandbookPage.Cover());
        pages.add(new HandbookPage.Slip());
        pages.add(new HandbookPage.Letter());
        int parts = Math.max(1, (chapters.size() + CONTENTS_PER_PAGE - 1) / CONTENTS_PER_PAGE);
        for (int part = 1; part <= parts; part++) {
            int first = (part - 1) * CONTENTS_PER_PAGE + 1;
            pages.add(new HandbookPage.Contents(
                    part, parts, first, Math.max(0, Math.min(CONTENTS_PER_PAGE, chapters.size() - first + 1))));
        }
        int sheets = HandbookControls.sheets();
        for (int part = 1; part <= sheets; part++) {
            pages.add(new HandbookPage.Controls(part, sheets));
        }
        int index = 0;
        for (Map.Entry<Identifier, HandbookChapter> chapter : chapters.entrySet()) {
            Set<Identifier> done = chapter.getValue().directives().stream()
                    .map(HandbookChapter.Entry::id)
                    .filter(completed::contains)
                    .collect(Collectors.toSet());
            if (visibility.get(index) == HandbookVisibility.FULL) {
                int textParts = pagesOf(part -> HandbookScreen.textKey(chapter.getKey(), part));
                for (int part = 1; part <= textParts; part++) {
                    if (!bound(chapter.getValue(), part, completed)) {
                        continue;
                    }
                    pages.add(new HandbookPage.ChapterText(
                            index + 1, chapter.getKey(), chapter.getValue(), part, textParts));
                }
                int controlParts = HandbookControls.sheets(chapter.getKey());
                for (int part = 1; part <= controlParts; part++) {
                    pages.add(new HandbookPage.ChapterControls(
                            index + 1, chapter.getKey(), chapter.getValue(), part, controlParts));
                }
            }
            pages.add(new HandbookPage.Chapter(
                    index + 1, chapter.getKey(), chapter.getValue(), visibility.get(index), done));
            index++;
        }
        pages.add(new HandbookPage.Appendix());
        int contractParts = pagesOf(HandbookScreen::contractKey);
        for (int part = 1; part <= contractParts; part++) {
            pages.add(new HandbookPage.Contract(part, contractParts));
        }
        return List.copyOf(pages);
    }

    /**
     * {@code pages} with the pencil sheets of {@code entries} bound in after the last chapter, before the end
     * page: a sheet for each
     * {@link #PENCILS_PER_PAGE} paths. No paths, no sheet: the map continues in pencil only once a Note has drawn
     * a path.
     */
    public static List<HandbookPage> withPencil(List<HandbookPage> pages, List<HandbookPage.PencilEntry> entries) {
        if (entries.isEmpty()) {
            return pages;
        }
        int sheets = (entries.size() + PENCILS_PER_PAGE - 1) / PENCILS_PER_PAGE;
        List<HandbookPage> bound = new ArrayList<>(pages);
        int end = 0;
        while (end < bound.size() && !(bound.get(end) instanceof HandbookPage.Appendix)) {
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

    /** Whether text page {@code part} of {@code chapter} is in the book: the step that binds it is done (ADR 0208). */
    private static boolean bound(HandbookChapter chapter, int part, Set<Identifier> completed) {
        return chapter.pages().isEmpty()
                || (part <= chapter.pages().size()
                        && completed.contains(chapter.pages().get(part - 1)));
    }

    /** How many pages in a row, counted from 1, the language file has a key for. */
    private static int pagesOf(IntFunction<String> key) {
        int count = 0;
        while (Language.getInstance().has(key.apply(count + 1))) {
            count++;
        }
        return count;
    }
}
