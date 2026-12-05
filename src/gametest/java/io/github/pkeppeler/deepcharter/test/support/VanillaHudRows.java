package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import java.util.List;

/**
 * Where vanilla's HUD draws on a GUI of a given size for a survival player on foot, from the 26.3 {@code Hud}'s own figures, so a test can
 * check that a HUD element a PR adds stays clear of it. {@link HudKeepClear} lists only the mod's own parts.
 *
 * <p>The centred lines (the action bar, the held item's name, the title and the subtitle) are as wide as their text, which can be the whole
 * GUI, so each is a full-width row; each includes the two pixels of backdrop {@code textWithBackdrop} draws when the text background is on.
 * The hotbar row leaves room for the off-hand slot and the hotbar attack indicator on either side. The status rows (experience, health,
 * food, armour and air) are one block, one row of hearts high: extra rows of hearts, and a ridden animal's hearts, draw higher.
 */
public final class VanillaHudRows {
    /** Half the hotbar's width. */
    private static final int HOTBAR_HALF = 91;
    /** The off-hand slot, or the hotbar attack indicator, beside the hotbar. */
    private static final int BESIDE_HOTBAR = 29;
    /** The backdrop around a centred line. */
    private static final int BACKDROP = 2;

    private static final int LINE = 9;

    private VanillaHudRows() {}

    /** Every row vanilla draws in on a GUI {@code guiWidth} x {@code guiHeight}. */
    public static List<HudKeepClear.Rect> rects(int guiWidth, int guiHeight) {
        int centre = guiWidth / 2;
        int middle = guiHeight / 2;
        return List.of(
                // The hotbar is 22 high, its selection frame 23.
                new HudKeepClear.Rect(
                        "hotbar",
                        centre - HOTBAR_HALF - BESIDE_HOTBAR,
                        guiHeight - 23,
                        2 * (HOTBAR_HALF + BESIDE_HOTBAR),
                        23),
                // Hearts and food at guiHeight - 39, armour and air a row of 10 above them.
                new HudKeepClear.Rect("status rows", centre - HOTBAR_HALF, guiHeight - 49, 2 * HOTBAR_HALF, 26),
                centredRow("held item name", guiWidth, guiHeight - 59, 1),
                // Drawn at guiHeight - 68, its text 4 above that.
                centredRow("action bar", guiWidth, guiHeight - 72, 1),
                // Scaled 4 from the middle, its text 10 above it.
                centredRow("title", guiWidth, middle - 4 * 10, 4),
                // Scaled 2 from the middle, its text 5 below it.
                centredRow("subtitle", guiWidth, middle + 2 * 5, 2));
    }

    /**
     * The rows of vanilla's HUD that a box of the mod's HUD, drawn above the hotbar, overlaps on a GUI {@code guiWidth}
     * x {@code guiHeight}: the hotbar, the status rows, the held item's name and the action bar. The title and subtitle
     * are left out: they sit mid-screen and show for a moment.
     */
    public static List<String> clashes(HudKeepClear.Rect box, int guiWidth, int guiHeight) {
        List<String> rows = List.of("hotbar", "status rows", "held item name", "action bar");
        return rects(guiWidth, guiHeight).stream()
                .filter(row -> rows.contains(row.what()) && row.overlaps(box))
                .map(HudKeepClear.Rect::what)
                .toList();
    }

    /**
     * Where vanilla's chat draws {@code lines} lines on a GUI {@code guiHeight} high, wrapped to {@code width} GUI
     * pixels at chat scale {@code scale}, each {@code lineHeight} chat units high, from the 26.3 {@code
     * ChatComponent}'s own figures: it scales by {@code scale} and moves 4 right, the lowest line's bottom sits at
     * {@code guiHeight - 40} and each line's backdrop runs from 4 left of the text to 8 past the wrap width, rounded
     * up to whole chat units.
     */
    public static HudKeepClear.Rect chat(int guiHeight, int width, double scale, int lines, int lineHeight) {
        int right = (int) Math.ceil(scale * (4 + Math.ceil(width / scale) + 4 + 4));
        int height = (int) Math.ceil(scale * lines * lineHeight);
        return new HudKeepClear.Rect("chat", 0, guiHeight - 40 - height, right, height);
    }

    /**
     * The open chat's input box on a GUI {@code guiWidth} x {@code guiHeight}, from the 26.3 {@code ChatScreen}: its
     * backdrop from 2 in from either side, 14 above the bottom down to 2 above it.
     */
    public static HudKeepClear.Rect chatInput(int guiWidth, int guiHeight) {
        return new HudKeepClear.Rect("chat input", 2, guiHeight - 14, guiWidth - 4, 12);
    }

    private static HudKeepClear.Rect centredRow(String what, int guiWidth, int textTop, int scale) {
        return new HudKeepClear.Rect(what, 0, textTop - scale * BACKDROP, guiWidth, scale * (LINE + 2 * BACKDROP));
    }
}
