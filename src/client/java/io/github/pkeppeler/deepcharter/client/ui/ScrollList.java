package io.github.pkeppeler.deepcharter.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * The scroll state of a terminal list that is longer than its screen, and everything a screen does with it: the first
 * row shown, its clamping, the "a-b OF n" hint, the narration that tells a player who cannot see the screen that there
 * are more rows, the bar beside the rows, the mouse wheel, and the keys. A button off the screen cannot take focus, so
 * Page Up and Page Down move the list a page, and Down or Tab from the last shown row (Up or Shift+Tab from the first)
 * moves it one row and focuses the row that came into view. The screen keeps what a row looks like and means.
 *
 * <p>The bar (#1616) is the one cue every terminal list gives that it holds more than it shows: an arrow cell at each
 * end, lit while rows are hidden past that end and dim once that end is reached, and a thumb on the track between whose
 * length and place are the share of the rows shown and where they sit. As on vanilla's list bars, the thumb drags and a
 * click on the track beside it moves a page; a click on an arrow moves a row. A list that fits draws none.
 */
public final class ScrollList {
    /** The shortest the thumb gets, so a long list's thumb can still be seen. */
    private static final int MIN_THUMB = 3;

    /** Empty for a list that shows no hint. */
    private final Optional<String> hintKey;

    private final IntSupplier total;
    private final IntSupplier visible;
    private final Runnable changed;
    private final List<CrtButton> shown = new ArrayList<>();
    private int first;
    /** The bar as the last layout placed it, which a click is tested against; empty while the list fits. */
    private Optional<Bar> bar = Optional.empty();
    /** While the thumb is dragged, how far below its top the pointer took it; empty otherwise. */
    private OptionalInt grab = OptionalInt.empty();

    /**
     * Where the bar is drawn: its outline from {@code left} to {@code right} and {@code top} to {@code bottom}
     * (exclusive), the up arrow's cell above {@code trackTop}, the down arrow's below {@code trackBottom}, and the
     * thumb from {@code thumbTop} to {@code thumbBottom}, both inside the track.
     */
    public record Bar(
            int left, int top, int right, int bottom, int trackTop, int trackBottom, int thumbTop, int thumbBottom) {
        boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }

    /**
     * @param hintKey the lang key of the hint, with the first row, the last row and the total as its arguments
     * @param total how many rows the list has
     * @param visible how many rows fit on the screen
     * @param changed runs when the first row shown changes, so the screen lays its buttons out again
     */
    public ScrollList(String hintKey, IntSupplier total, IntSupplier visible, Runnable changed) {
        this(Optional.of(hintKey), total, visible, changed);
    }

    /** A list that shows no hint, such as one the wheel scrolls and nothing else says is longer than the sheet. */
    public ScrollList(IntSupplier total, IntSupplier visible, Runnable changed) {
        this(Optional.empty(), total, visible, changed);
    }

    private ScrollList(Optional<String> hintKey, IntSupplier total, IntSupplier visible, Runnable changed) {
        this.hintKey = hintKey;
        this.total = total;
        this.visible = visible;
        this.changed = changed;
    }

    /** The index of the first row shown. */
    public int first() {
        return first;
    }

    /**
     * Starts a layout: keeps the first row inside the list, which may have changed size, and forgets the buttons and
     * the bar of the last layout.
     */
    public void beginLayout() {
        first = clamp(first);
        shown.clear();
        bar = Optional.empty();
    }

    /** Whether the list holds more rows than it shows, so it scrolls and draws its bar. */
    public boolean scrolls() {
        return visible.getAsInt() < total.getAsInt();
    }

    /** Whether rows are hidden above the first one shown. */
    public boolean moreAbove() {
        return first > 0;
    }

    /** Whether rows are hidden below the last one shown. */
    public boolean moreBelow() {
        return first + visible.getAsInt() < total.getAsInt();
    }

    /**
     * Places the bar at {@code x}, from {@code top} to {@code bottom}, beside the rows it scrolls, for {@link #drawBar}
     * and {@link #barClicked}; nothing is placed while the list fits. Call it after {@link #beginLayout}, so the thumb
     * is where the first row is.
     */
    public void placeBar(int x, int top, int bottom) {
        if (!scrolls()) {
            return;
        }
        int width = CrtTuning.current().scrollBarWidth();
        int trackTop = top + width;
        int trackBottom = bottom - width;
        int track = Math.max(0, trackBottom - trackTop);
        int rows = total.getAsInt();
        int thumb = Mth.clamp(track * visible.getAsInt() / rows, Math.min(track, MIN_THUMB), track);
        int thumbTop = trackTop + (track - thumb) * first / Math.max(1, rows - visible.getAsInt());
        bar = Optional.of(new Bar(x, top, x + width, bottom, trackTop, trackBottom, thumbTop, thumbTop + thumb));
    }

    /** The bar the last layout placed, or empty when the list fits. */
    public Optional<Bar> bar() {
        return bar;
    }

    /** Draws the bar the last layout placed, if any, in the theme's phosphor and dim colours. */
    public void drawBar(GuiGraphicsExtractor graphics) {
        bar.ifPresent(placed -> CrtDraw.scrollBar(graphics, placed, moreAbove(), moreBelow()));
    }

    /**
     * Scrolls to a click on the bar: a row on an arrow, a page on the track above or below the thumb; a click on the
     * thumb takes hold of it for {@link #barDragged}. False when the click is not on the bar.
     */
    public boolean barClicked(double x, double y) {
        if (bar.isEmpty() || !bar.get().contains(x, y)) {
            return false;
        }
        Bar placed = bar.get();
        if (y < placed.trackTop()) {
            scrollTo(first - 1);
        } else if (y >= placed.trackBottom()) {
            scrollTo(first + 1);
        } else if (y < placed.thumbTop()) {
            scrollTo(first - visible.getAsInt());
        } else if (y >= placed.thumbBottom()) {
            scrollTo(first + visible.getAsInt());
        } else {
            grab = OptionalInt.of((int) y - placed.thumbTop());
        }
        return true;
    }

    /** Moves the list with the thumb while it is dragged; false when no drag of the thumb is under way. */
    public boolean barDragged(double y) {
        if (grab.isEmpty() || bar.isEmpty()) {
            return false;
        }
        Bar placed = bar.get();
        int travel = (placed.trackBottom() - placed.trackTop()) - (placed.thumbBottom() - placed.thumbTop());
        if (travel > 0) {
            int along = (int) y - grab.getAsInt() - placed.trackTop();
            scrollTo(Math.round((float) along * (total.getAsInt() - visible.getAsInt()) / travel));
        }
        return true;
    }

    /** Ends a drag of the thumb, if one is under way. */
    public void barReleased() {
        grab = OptionalInt.empty();
    }

    /** Records the button of the next row shown, top to bottom, for the keys to find the focus in. */
    public <B extends CrtButton> B shown(B button) {
        shown.add(button);
        return button;
    }

    /** Shows the list from row {@code row}, kept inside the list, and lays the buttons out again if that moved it. */
    public void scrollTo(int row) {
        int clamped = clamp(row);
        if (clamped != first) {
            first = clamped;
            changed.run();
        }
    }

    /**
     * Brings row {@code row} into the rows shown without laying out again: for a screen that chooses where to open
     * before it adds its buttons.
     */
    public void openAt(int row) {
        first = clamp(Math.max(Math.min(first, row), row - visible.getAsInt() + 1));
    }

    private int clamp(int row) {
        return Mth.clamp(row, 0, Math.max(0, total.getAsInt() - visible.getAsInt()));
    }

    /** Which rows are shown, when the list is longer than the screen. */
    public Optional<String> hint() {
        int rows = visible.getAsInt();
        if (hintKey.isEmpty() || rows >= total.getAsInt()) {
            return Optional.empty();
        }
        return Optional.of(Component.translatable(hintKey.get(), first + 1, first + rows, total.getAsInt())
                .getString());
    }

    /** The screen's own narration, with the hint after it when there is one. */
    public Component narrate(Component narration) {
        return hint().<Component>map(hint -> Component.literal(narration.getString() + ". " + hint))
                .orElse(narration);
    }

    /** Scrolls a row to the wheel; false when it did not turn. */
    public boolean mouseScrolled(double scrollY) {
        if (scrollY == 0) {
            return false;
        }
        scrollTo(first - (int) Math.signum(scrollY));
        return true;
    }

    /** Scrolls to a key and moves the focus of {@code screen}; false when the key is not the list's. */
    public boolean keyPressed(KeyEvent event, ContainerEventHandler screen) {
        int focused = shown.indexOf(screen.getFocused());
        boolean forward = event.isDown() || (event.isCycleFocus() && !event.hasShiftDown());
        boolean backward = event.isUp() || (event.isCycleFocus() && event.hasShiftDown());
        if (focused >= 0 && forward && focused == shown.size() - 1 && first + shown.size() < total.getAsInt()) {
            scrollTo(first + 1);
            screen.setFocused(shown.getLast());
            return true;
        }
        if (focused == 0 && backward && first > 0) {
            scrollTo(first - 1);
            screen.setFocused(shown.getFirst());
            return true;
        }
        if (event.key() == InputConstants.KEY_PAGEDOWN) {
            scrollTo(first + visible.getAsInt());
            return true;
        }
        if (event.key() == InputConstants.KEY_PAGEUP) {
            scrollTo(first - visible.getAsInt());
            return true;
        }
        return false;
    }
}
