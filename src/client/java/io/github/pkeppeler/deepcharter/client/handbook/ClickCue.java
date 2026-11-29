package io.github.pkeppeler.deepcharter.client.handbook;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import io.github.pkeppeler.deepcharter.client.theme.Colors;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The handbook's mark of a thing a click opens (#1413), carried by the quest map's steps and the index card's items
 * (#1425): a chevron in faint ink inside the thing's right edge, and under the mouse a highlight behind it, the chevron
 * in full ink and the pointing hand. A thing a click would open but cannot now, as a card item in a window too small
 * for the catalogue, keeps its chevron in disabled ink, with no highlight and no hand. Its sizes are {@link
 * QuestMapTuning#clickCueSize()} and {@link QuestMapTuning#clickCueInset()}; its colours are the paper's hover fill,
 * faint ink, ink and disabled ink in {@link HandbookScreenTuning}.
 */
final class ClickCue {
    private ClickCue() {}

    /**
     * How much of a marked box's width, from its right edge in, the chevron takes: what the box's own text leaves free.
     */
    static int width() {
        QuestMapTuning q = QuestMapTuning.current();
        return q.clickCueInset() + q.clickCueSize() + 1;
    }

    /**
     * Marks the box from ({@code left}, {@code top}) to ({@code right}, {@code bottom}), exclusive, as one a click
     * opens. Draw it before the box's own content, because the highlight goes behind that.
     */
    static void draw(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom, boolean hovered) {
        HandbookScreenTuning t = HandbookScreenTuning.current();
        if (hovered) {
            graphics.fill(left, top, right, bottom, t.hoverFillColor());
            graphics.requestCursor(CursorTypes.POINTING_HAND);
        }
        chevron(graphics, right, top, bottom, hovered ? t.inkColor() : t.faintInkColor());
    }

    /**
     * Marks the box with right edge {@code right}, from {@code top} to {@code bottom}, exclusive, as one a click would
     * open but cannot now: the chevron alone, in disabled ink.
     */
    static void drawDisabled(GuiGraphicsExtractor graphics, int right, int top, int bottom) {
        chevron(graphics, right, top, bottom, HandbookScreenTuning.current().disabledInkColor());
    }

    private static void chevron(GuiGraphicsExtractor graphics, int right, int top, int bottom, int color) {
        QuestMapTuning q = QuestMapTuning.current();
        int size = q.clickCueSize();
        int tipX = right - 1 - q.clickCueInset();
        int midY = (top + bottom - 1) / 2;
        int ink = Colors.opaque(color);
        PaperDraw.line(graphics, tipX - size, midY - size, tipX, midY, ink, 1, 0);
        PaperDraw.line(graphics, tipX - size, midY + size, tipX, midY, ink, 1, 0);
    }
}
