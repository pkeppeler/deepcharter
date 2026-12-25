package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Mth;

/**
 * A page whose text sits at fixed places, which {@link SheetFlow} does not flow onto more sheets: its lines are placed
 * once, both to draw them and to measure that they stay on the paper, above the stamp at its foot. The page knows the
 * lang key of every line it was given, and of a line's arguments.
 */
final class FixedPage {
    /**
     * The sheet a page is laid on: the text column, the line centred lines are centred on, the paper's sides inside the
     * binding, the lowest row text may end on, and the row a stamp at the foot is centred on.
     */
    record Sheet(Font font, int textLeft, int textWidth, int centreX, int left, int right, int bottom, int stampY) {
        /** The widest a line centred on the sheet can be and stay on the paper. */
        int centredRoom() {
            return right - left - 2;
        }
    }

    private final Sheet sheet;
    private final List<Consumer<GuiGraphicsExtractor>> ink = new ArrayList<>();
    /** By key, how many pixels its line runs past the sheet's sides; 0 or less for one that wraps to the column. */
    private final Map<String, Integer> sides = new HashMap<>();

    private int y;
    private int inkBottom;
    /** The lowest row the text may end on: the sheet's foot, or the top of the stamp there. */
    private int floor;

    FixedPage(Sheet sheet, int top) {
        this.sheet = sheet;
        y = top;
        inkBottom = top;
        floor = sheet.bottom();
    }

    void gap(int pixels) {
        y += pixels;
    }

    void centred(Component text, float scale, int color) {
        int top = y;
        ink.add(graphics -> PaperDraw.centered(graphics, sheet.font(), text, sheet.centreX(), top, scale, color));
        record(text, Mth.ceil(sheet.font().width(PaperDraw.ink(text, color)) * scale) - sheet.centredRoom());
        inkBottom = top + Math.round(sheet.font().lineHeight * scale);
        y = inkBottom + 2;
    }

    /** A line of its own centred on {@code x}, off the middle of the sheet. */
    void centredAt(Component text, int x, int color) {
        int top = y;
        int half = (sheet.font().width(PaperDraw.ink(text, color)) + 1) / 2;
        ink.add(graphics -> PaperDraw.centered(graphics, sheet.font(), text, x, top, 1, color));
        record(text, Math.max(x + half - sheet.right(), sheet.left() - x + half));
        inkBottom = top + sheet.font().lineHeight;
        y = inkBottom + 2;
    }

    void wrapped(Component text, int color) {
        int top = y;
        ink.add(graphics ->
                PaperDraw.wrapped(graphics, sheet.font(), text, sheet.textLeft(), top, sheet.textWidth(), color));
        record(text, Integer.MIN_VALUE);
        y += PaperDraw.wrappedHeight(sheet.font(), text, sheet.textWidth());
        inkBottom = y - 1;
    }

    void stamp(Component text, float degrees, int color) {
        ink.add(graphics ->
                PaperDraw.stamp(graphics, sheet.font(), text, sheet.centreX(), sheet.stampY(), degrees, color));
        record(text, 2 * PaperDraw.stampHalfWidth(sheet.font(), text) - sheet.centredRoom());
        floor = sheet.stampY() - PaperDraw.stampReach(sheet.font(), text, degrees);
    }

    private void record(Component text, int over) {
        if (text.getContents() instanceof TranslatableContents translated) {
            sides.merge(translated.getKey(), over, Math::max);
            for (Object argument : translated.getArgs()) {
                if (argument instanceof Component component) {
                    record(component, Integer.MIN_VALUE);
                }
            }
        }
    }

    void draw(GuiGraphicsExtractor graphics) {
        ink.forEach(line -> line.accept(graphics));
    }

    boolean has(String key) {
        return sides.containsKey(key);
    }

    /** How far the line of {@code key}, which this page {@link #has}, runs off the sides of the sheet. */
    TextFit widthFit(String key) {
        return new TextFit(
                Objects.requireNonNull(sides.get(key), () -> "no line of this page is " + key),
                "a line " + sheet.centredRoom() + " px wide at most");
    }

    /** How far this page's text runs past the row it must end on. */
    TextFit depthFit() {
        return new TextFit(inkBottom - floor, "a page whose text ends by y " + floor);
    }
}
