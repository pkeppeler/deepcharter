package io.github.pkeppeler.deepcharter.client.handbook;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Where the player left the handbook: the page, the part at the top of its sheet, and the picked step of each chapter's
 * flowchart. The book opens there next time. {@link #SESSION} is the one a player's own opening uses; it is forgotten
 * on leaving a world. Client thread.
 */
public final class HandbookMemory {
    /** What {@link HandbookScreen#open} uses. */
    static final HandbookMemory SESSION = new HandbookMemory();

    /** The page left open, by what it is rather than its place in the book, which moves when a chapter is bound. */
    private String page = "";

    /**
     * The lang key of the part at the top of the sheet left open; empty for a chapter's steps and a page of no parts.
     */
    private String part = "";
    /** Which line of that part, from 0, is at the top of the sheet. */
    private int line;

    /** The step picked on each chapter's index card, by chapter number; a chapter with none shows its current step. */
    private final Map<Integer, Identifier> picks = new HashMap<>();

    /** Remembers {@code page} as the one the book was left on, with line {@code line} of {@code part} at the top. */
    void remember(HandbookPage page, String part, int line) {
        this.part = part;
        this.line = line;
        this.page = key(page);
    }

    String part() {
        return part;
    }

    int line() {
        return line;
    }

    /**
     * The index in {@code pages} of the page left open, else the cover.
     */
    int pageIn(List<HandbookPage> pages) {
        for (int index = 0; index < pages.size(); index++) {
            if (key(pages.get(index)).equals(page)) {
                return index;
            }
        }
        return 0;
    }

    private static String key(HandbookPage page) {
        return switch (page) {
            case HandbookPage.Cover cover -> "cover";
            case HandbookPage.Slip slip -> "slip";
            case HandbookPage.Letter letter -> "letter";
            case HandbookPage.Contents contents -> "contents";
            case HandbookPage.Controls controls -> "controls";
            case HandbookPage.Chapter chapter -> "chapter:" + chapter.number();
            case HandbookPage.Pencil pencil -> "pencil:" + pencil.part();
            case HandbookPage.Appendix appendix -> "appendix";
            case HandbookPage.Contract contract -> "contract";
        };
    }

    /** The step picked on chapter {@code number}'s card, or null when the player has picked none. */
    @Nullable
    Identifier picked(int number) {
        return picks.get(number);
    }

    /** Remembers {@code step} as the one picked on chapter {@code number}'s card. */
    void pick(int number, Identifier step) {
        picks.put(number, step);
    }

    /** Forgets everything: the next opening is at the cover. */
    public static void forgetSession() {
        SESSION.page = "";
        SESSION.part = "";
        SESSION.line = 0;
        SESSION.picks.clear();
    }
}
