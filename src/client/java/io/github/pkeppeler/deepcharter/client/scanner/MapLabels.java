package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen.Written;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;

/** Writes the labels of one view of the explored map in one frame, each clear of the marks and of those before it. */
final class MapLabels {
    /** The height of the terminals' letters. */
    static final int LETTERS = 7;

    /** Clear pixels between a label and anything else. */
    static final int CLEAR = 2;

    /** What of the scan a label would hide: a warning or a find never, an ore only when no other place is free. */
    enum Hidden {
        NOTHING,
        ORE,
        WARNING
    }

    private final Function<ScreenRectangle, Hidden> hidden;
    private final GuiGraphicsExtractor graphics;
    private final Font font;
    private final ScannerLook look;
    private final ScreenRectangle view;
    private final List<ScreenRectangle> taken = new ArrayList<>();
    /** As {@link #taken}, for what moves with the live scan: kept off, but no reason to lay the distances out anew. */
    private final List<ScreenRectangle> moving = new ArrayList<>();

    private final Map<ScreenRectangle, Written> written = new HashMap<>();

    MapLabels(
            GuiGraphicsExtractor graphics,
            Font font,
            ScannerLook look,
            ScreenRectangle view,
            Function<ScreenRectangle, Hidden> hidden) {
        this.graphics = graphics;
        this.font = font;
        this.look = look;
        this.view = view;
        this.hidden = hidden;
    }

    /** {@code text} in the terminals' font. */
    static Component type(Component text) {
        return CrtText.terminal(text.getString());
    }

    int width(Component text) {
        return font.width(type(text));
    }

    /** Keeps later labels off {@code mark}. */
    void keepClear(ScreenRectangle mark) {
        taken.add(mark);
    }

    /** Where the live scan's lines are: kept off like {@link #taken}, but no part of what is laid out anew for. */
    private final List<ScreenRectangle> lines = new ArrayList<>();

    /** Set while {@link #givingWay} places. */
    private boolean givesWay;

    /**
     * Runs {@code placing} as if nothing moved, so that what it places stays put; what of it meets something that moves
     * is not drawn.
     */
    <T> T givingWay(Supplier<T> placing) {
        givesWay = true;
        try {
            return placing.get();
        } finally {
            givesWay = false;
        }
    }

    /** As {@link #place(Component, int, int, int)}, for one of the live scan's lines ({@link #lines}). */
    boolean placeLine(Component text, int left, int top, int colour) {
        if (!place(text, left, top, colour)) {
            return false;
        }
        lines.add(taken.removeLast());
        return true;
    }

    /** What {@code text} written at {@code spot} covers. */
    ScreenRectangle boxOf(Component text, ScreenPosition spot) {
        return box(text, spot.x(), spot.y());
    }

    boolean isUnderMoving(ScreenRectangle box) {
        return moving.stream().anyMatch(box::overlaps);
    }

    /** Whether {@code text} written at {@code spot} would meet something that moves. */
    boolean isUnderMoving(Component text, ScreenPosition spot) {
        return isUnderMoving(box(text, spot.x(), spot.y()));
    }

    /** As {@link #keepClear}, for a mark that moves ({@link #taken}). */
    void keepClearMoving(ScreenRectangle mark) {
        moving.add(mark);
    }

    /**
     * Writes {@code text} at ({@code left}, {@code top}) if it is whole and clear there and hides no warning of the
     * scan's, and answers whether it was.
     */
    boolean place(Component text, int left, int top) {
        return place(text, left, top, look.rulerLabelColor());
    }

    /** As {@link #place(Component, int, int)}, in {@code colour}. */
    boolean place(Component text, int left, int top, int colour) {
        ScreenRectangle box = box(text, left, top);
        if (!isClear(box) || hidden.apply(box) == Hidden.WARNING) {
            return false;
        }
        write(text, box, colour);
        return true;
    }

    /**
     * Writes {@code text} at the best of {@code spots}: the first off {@code frame}, else the first that hides
     * nothing of the scan, else the first that hides no more than ore. Answers which, or empty when there is none.
     */
    Optional<ScreenPosition> place(Component text, List<ScreenPosition> spots, Optional<ScreenRectangle> frame) {
        Optional<ScreenPosition> clean = Optional.empty();
        Optional<ScreenPosition> overOre = Optional.empty();
        for (ScreenPosition spot : spots) {
            ScreenRectangle box = box(text, spot.x(), spot.y());
            if (!isClear(box)) {
                continue;
            }
            if (frame.filter(box::overlaps).isEmpty()) {
                write(text, box);
                return Optional.of(spot);
            }
            Hidden under = hidden.apply(box);
            if (under == Hidden.NOTHING && clean.isEmpty()) {
                clean = Optional.of(spot);
            } else if (under == Hidden.ORE && overOre.isEmpty()) {
                overOre = Optional.of(spot);
            }
        }
        Optional<ScreenPosition> best = clean.isPresent() ? clean : overOre;
        best.ifPresent(spot -> write(text, box(text, spot.x(), spot.y())));
        return best;
    }

    /** Writes {@code text} in {@code spot}, where an earlier frame found it a place. */
    void write(Component text, ScreenPosition spot) {
        write(text, box(text, spot.x(), spot.y()));
    }

    /** Writes {@code text} at ({@code left}, {@code top}) in {@code colour}, whatever it lies on. */
    void write(Component text, int left, int top, int colour) {
        write(text, box(text, left, top), colour);
    }

    /** Whether nothing is written or kept clear where {@code text} would be at ({@code left}, {@code top}). */
    boolean isFree(Component text, int left, int top) {
        return isFree(box(text, left, top));
    }

    boolean isFree(ScreenRectangle box) {
        return kept().noneMatch(other -> other.overlaps(box));
    }

    /** Keeps later labels off where {@code text} would be at {@code spot}: they would be read as its line's. */
    void reserve(Component text, ScreenPosition spot) {
        taken.add(box(text, spot.x(), spot.y()));
    }

    /** The labels written, with where. */
    Map<ScreenRectangle, Written> written() {
        return written;
    }

    /** What a label keeps off now. */
    private Stream<ScreenRectangle> kept() {
        Stream<ScreenRectangle> still = Stream.concat(taken.stream(), lines.stream());
        return givesWay ? still : Stream.concat(still, moving.stream());
    }

    /** What later labels keep off so far, what moves aside. */
    List<ScreenRectangle> taken() {
        return List.copyOf(taken);
    }

    /** Whether {@code box} is whole in the view and clear of all that is taken. */
    private boolean isClear(ScreenRectangle box) {
        ScreenRectangle room = new ScreenRectangle(
                box.left() - CLEAR, box.top() - CLEAR, box.width() + 2 * CLEAR, box.height() + 2 * CLEAR);
        return box.left() >= view.left()
                && box.right() <= view.right()
                && box.top() >= view.top()
                && box.bottom() <= view.bottom()
                && kept().noneMatch(other -> other.overlaps(room));
    }

    /** Writes {@code text} as near ({@code left}, {@code top}) as it is whole, whatever it lies on. */
    void force(Component text, int left, int top) {
        write(
                text,
                box(
                        text,
                        Math.clamp(left, view.left() + 1, Math.max(view.left() + 1, view.right() - width(text) - 1)),
                        Math.clamp(top, view.top() + 1, Math.max(view.top() + 1, view.bottom() - LETTERS - 1))));
    }

    private ScreenRectangle box(Component text, int left, int top) {
        return new ScreenRectangle(left - 1, top - 1, width(text) + 2, LETTERS + 2);
    }

    private void write(Component text, ScreenRectangle box) {
        write(text, box, look.rulerLabelColor());
    }

    private void write(Component text, ScreenRectangle box, int colour) {
        taken.add(box);
        if (givesWay && isUnderMoving(box)) {
            return;
        }
        written.put(box, new Written(text.getString(), colour));
        graphics.fill(box.left(), box.top(), box.right(), box.bottom(), look.rulerLabelBackColor());
        graphics.text(font, type(text), box.left() + 1, box.top() + 1, colour, false);
    }
}
