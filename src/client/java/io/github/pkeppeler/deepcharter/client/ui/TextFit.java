package io.github.pkeppeler.deepcharter.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

/**
 * How a lang line fits the panel that draws it (#1559): {@code over} is how many pixels it runs past the panel, 0 or
 * less when it fits, and {@code room} names the panel's room at the size it was laid out at.
 */
public record TextFit(int over, String room) {
    /**
     * The pixels a tooltip takes beside its widest line: the game keeps a tooltip 4 pixels off the screen's left edge,
     * and its frame reaches about as far on the right. The game never wraps a tooltip's line.
     */
    private static final int TOOLTIP_FRAME = 8;

    /** How {@code line} of a tooltip, in the game's {@code font}, fits a GUI {@code guiWidth} wide. */
    // test-seam: the lang-fit gate (#2167) measures every tooltip line against the screen the game draws it on
    public static TextFit tooltip(Font font, Component line, int guiWidth) {
        int room = guiWidth - TOOLTIP_FRAME;
        return new TextFit(font.width(line) - room, "a tooltip line " + room + " px wide");
    }

    /** A line its panel does not draw at this size (a sheet too narrow for the margin column): nothing to overflow. */
    public static final TextFit NOT_DRAWN = new TextFit(Integer.MIN_VALUE, "not drawn at this size");
}
