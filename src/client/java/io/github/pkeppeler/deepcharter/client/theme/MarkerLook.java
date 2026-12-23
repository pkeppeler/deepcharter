package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.theme.ThemeData;

/**
 * How a marker toward a place looks ({@code theme/marker.json}): the free one to a player's own wreck (#2262).
 * Colours are ARGB, lengths are GUI pixels.
 *
 * @param iconPixels the diamond's and the pointer's side, odd so each has a middle pixel
 * @param margin how near the screen's edge the pointer of a place out of view sits
 * @param gap space between the icon and its label
 * @param wreckColor the icon and name of the marker to the player's own wreck
 * @param textColor the line with how far and how deep
 * @param frameColor the one-pixel outline round the icon
 * @param nearBlocks up to this distance the marker is drawn in full
 * @param farBlocks from this distance on it is as faint as it gets
 * @param farAlpha how opaque it is that far off, 0 to 255: never 0, so it never vanishes
 */
public record MarkerLook(
        int iconPixels,
        int margin,
        int gap,
        int wreckColor,
        int textColor,
        int frameColor,
        int nearBlocks,
        int farBlocks,
        int farAlpha) {
    public static MarkerLook current() {
        return UiTheme.current().marker();
    }

    public static MarkerLook of(ThemeData d) {
        int iconPixels = d.integer("iconPixels", 5, 31);
        if (iconPixels % 2 == 0) {
            throw d.conflict("a marker has an odd side, so it has a middle pixel, got " + iconPixels, "iconPixels");
        }
        int nearBlocks = d.integer("nearBlocks", 0);
        int farBlocks = d.integer("farBlocks", 1);
        if (farBlocks <= nearBlocks) {
            throw d.conflict("farBlocks must be more than nearBlocks, got " + farBlocks, "farBlocks", "nearBlocks");
        }
        return new MarkerLook(
                iconPixels,
                d.integer("margin", 0, 100),
                d.integer("gap", 0, 20),
                d.color("wreckColor"),
                d.color("textColor"),
                d.color("frameColor"),
                nearBlocks,
                farBlocks,
                d.integer("farAlpha", 32, 255));
    }

    /** How opaque a marker {@code blocks} away is, 0 to 255. */
    public int alpha(double blocks) {
        double faded = Math.clamp((blocks - nearBlocks) / (farBlocks - nearBlocks), 0.0, 1.0);
        return (int) Math.round(255 + (farAlpha - 255) * faded);
    }
}
