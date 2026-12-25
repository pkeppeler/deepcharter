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
 * @param shellColor the edge of the known ground where it ends in rock: its alpha is how bright it is
 * @param openEndColor as {@code shellColor}, where it ends in open space, as a cave does that was not seen to its walls
 * @param topPercent how bright a face that looks up is, of its colour
 * @param sidePercent one that looks north or south
 * @param otherSidePercent one that looks west or east
 * @param bottomPercent one that looks down
 * @param markGonePixels ore or gas this many screen pixels wide or less does not show: from afar it is a haze
 * @param markFullPixels one this wide or more is as bright as its colour, with the steps between
 * @param markGlowPercent how wide the glow round a mark is, of the mark
 * @param tunnelPixels the least width of a tunnel, in screen pixels
 * @param findPixels the least width of the mark of a find, which never fades
 * @param shellPixels the shell is as bright as its colour where a block is this many screen pixels wide, and dimmer
 *     with the distance past it
 * @param shellFarPercent how bright it is at the least
 * @param postColor the post through the pod that shows the depth
 * @param surfaceColor the outline of the surface over the known ground
 * @param scanColor the edge of what the scanner reads now
 */
public record XrayLook(
        int backColor,
        int tunnelColor,
        int crewColor,
        int lavaColor,
        int caveColor,
        int shellColor,
        int openEndColor,
        int topPercent,
        int sidePercent,
        int otherSidePercent,
        int bottomPercent,
        double markGonePixels,
        double markFullPixels,
        int markGlowPercent,
        double tunnelPixels,
        double findPixels,
        double shellPixels,
        int shellFarPercent,
        int postColor,
        int surfaceColor,
        int scanColor) {
    public static XrayLook current() {
        return UiTheme.current().xray();
    }

    public static XrayLook of(ThemeData d) {
        double gone = d.decimal("markGonePixels", 0, 32);
        double full = d.decimal("markFullPixels", 0, 64);
        if (full <= gone) {
            throw d.conflict("a mark is full wider than it is gone", "markGonePixels", "markFullPixels");
        }
        return new XrayLook(
                d.color("backColor"),
                d.color("tunnelColor"),
                d.color("crewColor"),
                d.color("lavaColor"),
                d.color("caveColor"),
                d.color("shellColor"),
                d.color("openEndColor"),
                d.integer("topPercent", 0, 100),
                d.integer("sidePercent", 0, 100),
                d.integer("otherSidePercent", 0, 100),
                d.integer("bottomPercent", 0, 100),
                gone,
                full,
                d.integer("markGlowPercent", 100, 400),
                d.decimal("tunnelPixels", 0, 16),
                d.decimal("findPixels", 3, 32),
                d.decimal("shellPixels", 0.1, 64),
                d.integer("shellFarPercent", 0, 100),
                d.color("postColor"),
                d.color("surfaceColor"),
                d.color("scanColor"));
    }
}
