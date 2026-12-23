package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;

/** Writes the labels of one view of the explored map in one frame, each clear of the marks and of those before it. */
final class MapLabels {
    /** The height of the terminals' letters. */
    static final int LETTERS = 7;

    /** Clear pixels between a label and anything else. */
    static final int CLEAR = 2;

    private final GuiGraphicsExtractor graphics;
    private final Font font;
    private final ScannerLook look;
    private final ScreenRectangle view;
    private final List<ScreenRectangle> taken = new ArrayList<>();

    MapLabels(GuiGraphicsExtractor graphics, Font font, ScannerLook look, ScreenRectangle view) {
        this.graphics = graphics;
        this.font = font;
        this.look = look;
        this.view = view;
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

    /**
     * Writes {@code text} at ({@code left}, {@code top}) if it is whole and clear there, and answers whether it was.
     */
    boolean place(Component text, int left, int top) {
        ScreenRectangle box = box(text, left, top);
        ScreenRectangle room = new ScreenRectangle(
                box.left() - CLEAR, box.top() - CLEAR, box.width() + 2 * CLEAR, box.height() + 2 * CLEAR);
        boolean whole = box.left() >= view.left()
                && box.right() <= view.right()
                && box.top() >= view.top()
                && box.bottom() <= view.bottom();
        if (!whole || taken.stream().anyMatch(other -> other.overlaps(room))) {
            return false;
        }
        write(text, box, look.rulerLabelColor());
        return true;
    }

    /** Writes {@code text} as near ({@code left}, {@code top}) as it is whole, whatever it lies on. */
    void force(Component text, int left, int top, int colour) {
        write(
                text,
                box(
                        text,
                        Math.clamp(left, view.left() + 1, Math.max(view.left() + 1, view.right() - width(text) - 1)),
                        Math.clamp(top, view.top() + 1, Math.max(view.top() + 1, view.bottom() - LETTERS - 1))),
                colour);
    }

    private ScreenRectangle box(Component text, int left, int top) {
        return new ScreenRectangle(left - 1, top - 1, width(text) + 2, LETTERS + 2);
    }

    private void write(Component text, ScreenRectangle box, int colour) {
        taken.add(box);
        graphics.fill(box.left(), box.top(), box.right(), box.bottom(), look.rulerLabelBackColor());
        graphics.text(font, type(text), box.left() + 1, box.top() + 1, colour, false);
    }
}
