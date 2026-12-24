package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.theme.ThemeData;

/**
 * How the 3D view of the explored mine looks ({@code theme/xray.json}, #2292). Colours are ARGB. The marks of ore are
 * the scanner's ({@link ScannerLook}).
 *
 * @param backColor what is not explored
 * @param tunnelColor what the player dug or walked
 * @param crewColor what only their crew dug or walked
 * @param lavaColor lava
 * @param caveColor the walls of open space that was only seen: its alpha is how much they hide
 * @param shellColor the edge of the known ground: its alpha is how bright it is
 * @param topPercent how bright a face that looks up is, of its colour
 * @param sidePercent one that looks north or south
 * @param otherSidePercent one that looks west or east
 * @param bottomPercent one that looks down
 * @param pointPixels the least width of a mark, in screen pixels
 * @param pointGlowPercent how much wider the glow round a mark is than the mark
 */
public record XrayLook(
        int backColor,
        int tunnelColor,
        int crewColor,
        int lavaColor,
        int caveColor,
        int shellColor,
        int topPercent,
        int sidePercent,
        int otherSidePercent,
        int bottomPercent,
        int pointPixels,
        int pointGlowPercent) {
    public static XrayLook current() {
        return UiTheme.current().xray();
    }

    public static XrayLook of(ThemeData d) {
        return new XrayLook(
                d.color("backColor"),
                d.color("tunnelColor"),
                d.color("crewColor"),
                d.color("lavaColor"),
                d.color("caveColor"),
                d.color("shellColor"),
                d.integer("topPercent", 0, 100),
                d.integer("sidePercent", 0, 100),
                d.integer("otherSidePercent", 0, 100),
                d.integer("bottomPercent", 0, 100),
                d.integer("pointPixels", 1, 32),
                d.integer("pointGlowPercent", 100, 400));
    }
}
