package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.client.theme.PodPaintLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * A square of a pod's paint beside its serial (#1601), so a pilot matches the pod on a screen to the one in the bay.
 * The serial itself stays in phosphor, which reads on every theme; the chip carries the colour, framed in phosphor so
 * even the darkest paint stands off the glass.
 */
public final class PaintChip {
    /** The room between a chip and the text it stands beside. */
    public static final int GAP = 3;

    private PaintChip() {}

    /** The chip's side for {@code font}: a capital letter's height, so it sits on the text line. */
    public static int size(Font font) {
        return font.lineHeight - 1;
    }

    /** The width a chip and its gap take before text. */
    public static int width(Font font) {
        return size(font) + GAP;
    }

    /** Draws the chip of {@code paint} with its top left at {@code x}, {@code y}. */
    public static void draw(GuiGraphicsExtractor graphics, Font font, HullPaint paint, int x, int y) {
        int size = size(font);
        graphics.fill(x, y, x + size, y + size, PodPaintLook.current().colorOf(paint));
        CrtDraw.border(graphics, x, y, x + size, y + size, CrtTuning.current().phosphorColor());
    }
}
