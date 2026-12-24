package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.theme.ThemeData;
import java.util.EnumMap;
import java.util.Map;

/**
 * How the scanner minimap looks ({@code theme/scanner.json}). Colours are ARGB. The HUD draws a cell as the block's own texture from the block atlas; neither that nor fill() reads
 * world light. The flat colours below are what a cell with no usable sprite falls back to, and the shades, lifts and tints are laid
 * over the texture ({@code #00000000} turns one off).
 *
 * @param cellPixels GUI pixels per cell
 * @param margin GUI pixels between the panel and the screen edge
 * @param titleColor the panel's title
 * @param airColor air, and the panel's background
 * @param outOfRangeColor the cockpit window's background beyond the scanned area: the part of the window a tier's whole cells do not reach, which shows nothing real
 * @param outOfRangeLineColor every other row of that background, so that it reads as the instrument's unscanned raster and never as the flat air of an empty cell
 * @param rockColor solid rock, when its block has no usable sprite
 * @param oreColor ore, when its block has no usable sprite
 * @param goldOreColor gold ore, when its block has no usable sprite
 * @param lavaColor a cell with lava in the plane, on a scanner that marks lava, when lava has no usable sprite
 * @param lavaNearColor a cell with lava only beside the plane, when lava has no usable sprite
 * @param gasColor a gas pocket, when its block has no usable sprite
 * @param rockShadeColor laid over the texture of every rock cell, so that the flecks of an ore stand out from the grain around it
 * @param oreLiftColor laid over the texture of every ore cell: the brightness lift that keeps ore as easy to spot as its flat colour was
 * @param goldOreLiftColor as {@code oreLiftColor}, for gold ore
 * @param oreOutlineColor a one-pixel frame round every ore cell, drawn over the texture: it is what makes an ore stand out of the rock
 * @param goldOreOutlineColor as {@code oreOutlineColor}, for gold ore
 * @param oreOutlineMinPixels the smallest cell, in screen pixels, that gets the frame; a smaller cell is all frame, so its lift carries the ore alone
 * @param lavaTintColor laid over the texture of a cell with lava in the plane: red, so that lava is not mistaken for the orange flecks of an ore
 * @param lavaNearShadeColor laid over the texture of a cell with lava only beside the plane: dim, so that it recedes behind the lava in the plane
 * @param gasTintColor laid over the texture of a gas pocket, which looks like stone and so needs a colour to read as gas
 * @param podColor the ridden pod
 * @param frameColor the panel's frame
 * @param oreMarkBelowPixels a cell drawn in fewer screen pixels than this cannot show a texture: an ore cell is then one flat mark of its ore's colour, and rock takes {@code smallRockShadeColor}
 * @param smallRockShadeColor laid over rock in place of {@code rockShadeColor} when cells are smaller than {@code oreMarkBelowPixels}, so the marks stand out of it
 * @param oreMarkColors the mark of each of the mod's ores in a small cell: bright, and told apart by hue
 * @param rulerTickBlocks blocks of depth between the ticks of the depth ruler down the map's left edge
 * @param rulerLabelBlocks blocks of depth between its labelled ticks; a multiple of it where cells are too small for
 *     labels this close
 * @param rulerLabelGapPixels the fewest GUI pixels from one label's row to the next: where cells are small, labels skip
 *     rows to keep it
 * @param rulerTickPixels GUI pixels a tick reaches in from the edge
 * @param rulerLabelTickPixels GUI pixels a labelled tick reaches in; its label starts just past it
 * @param rulerPodMarkPixels GUI pixels the mark on the player's row reaches in
 * @param rulerTickColor the ruler's ticks
 * @param rulerLabelColor the ruler's labels: the altimeter's number of feet for the row
 * @param rulerLabelBackColor the backing under a label, so that it reads over the rock
 * @param rulerPodMarkColor the mark on the player's row
 * @param rockGrainLevels how many levels (of 255) two quadrants of a rock cell are lightened, and the other two
 *     darkened, in a pattern its block's place picks, so uniform rock shows a grain that moves past as the pod digs.
 *     The cell's mean colour does not move, so bands of rock and ore marks keep their contrast; kept small so the grain
 *     reads as texture, not as a mark; {@code 0} turns it off
 * @param locator the wreck locator's panel beside the scanner (#1676)
 * @param finds how the scanner draws a find (#1659)
 * @param cavity how the scanner draws a cavity under the pod (#1392)
 * @param explored how the explored map draws its crosshair and its depths (#2264)
 */
public record ScannerLook(
        int cellPixels,
        int margin,
        int titleColor,
        int airColor,
        int outOfRangeColor,
        int outOfRangeLineColor,
        int rockColor,
        int oreColor,
        int goldOreColor,
        int lavaColor,
        int lavaNearColor,
        int gasColor,
        int rockShadeColor,
        int oreLiftColor,
        int goldOreLiftColor,
        int oreOutlineColor,
        int goldOreOutlineColor,
        int oreOutlineMinPixels,
        int lavaTintColor,
        int lavaNearShadeColor,
        int gasTintColor,
        int podColor,
        int frameColor,
        int oreMarkBelowPixels,
        int smallRockShadeColor,
        Map<OreType, Integer> oreMarkColors,
        int rulerTickBlocks,
        int rulerLabelBlocks,
        int rulerLabelGapPixels,
        int rulerTickPixels,
        int rulerLabelTickPixels,
        int rulerPodMarkPixels,
        int rulerTickColor,
        int rulerLabelColor,
        int rulerLabelBackColor,
        int rulerPodMarkColor,
        int rockGrainLevels,
        Locator locator,
        Finds finds,
        Cavity cavity,
        Explored explored) {
    /**
     * How the scanner draws the gaps it senses under the pod (#1392): the open cells the pod would fall through,
     * under its column, washed and edged, and the nearest hard fall's depth at the bottom of the map.
     *
     * @param tintColor laid over the open cells of a fall that lands hard, so the drop reads apart from open space
     *     beside the pod
     * @param edgeColor a one-pixel line down each side of those cells and across the floor where it shows
     * @param textColor the {@code VOID <blocks>} line at the bottom of the map that names the nearest hard fall
     * @param softTintColor as {@code tintColor}, for a gap that lands soft: neutral, so it reads as open, not as danger
     * @param softEdgeColor as {@code edgeColor}, for a gap that lands soft
     */
    public record Cavity(int tintColor, int edgeColor, int textColor, int softTintColor, int softEdgeColor) {
        static Cavity of(ThemeData d) {
            return new Cavity(
                    d.color("cavityTintColor"),
                    d.color("cavityEdgeColor"),
                    d.color("cavityTextColor"),
                    d.color("cavitySoftTintColor"),
                    d.color("cavitySoftEdgeColor"));
        }
    }

    /**
     * How the scanner draws a find (#1659). A tier that glints at one draws its host rock with {@code glintTintColor}
     * over it and a {@code glintColor} frame; a tier that names its kind draws it as an ore, framed in
     * {@code glintColor}. In a cell under {@code oreMarkBelowPixels} a glint is a flat {@code glintColor} mark and a
     * named find a flat mark of its kind's colour.
     *
     * @param glintTintColor laid over the host rock of a find the tier does not name
     * @param glintColor the frame of a find cell, and the flat mark of a glint in a small cell
     * @param kindMarkColors the flat mark of each kind of find in a small cell
     * @param crateMarkColor the flat mark of a deep crate (#1653) in a small cell, glinting or named "crate cave", and
     *     the frame of its glint
     * @param caveGlintTintColor laid over a deep crate's cell on a tier that glints at it, apart from a find's glint
     * @param vaultMarkColor the mark of the first colony's vault (#1878), at the map's edge while it lies beyond it
     * @param heardMarkColor the mark of what the passive listener hears, on a pod with the fossil sensor (#1878)
     * @param heardTextColor the line under the map that names the nearest thing the listener hears
     */
    public record Finds(
            int glintTintColor,
            int glintColor,
            Map<FindKind, Integer> kindMarkColors,
            int crateMarkColor,
            int caveGlintTintColor,
            int vaultMarkColor,
            int heardMarkColor,
            int heardTextColor) {
        public Finds {
            kindMarkColors = Map.copyOf(kindMarkColors);
        }

        static Finds of(ThemeData d) {
            Map<FindKind, Integer> marks = new EnumMap<>(FindKind.class);
            for (FindKind kind : FindKind.values()) {
                marks.put(kind, d.color(kind.blockId().getPath() + "MarkColor"));
            }
            return new Finds(
                    d.color("findGlintTintColor"),
                    d.color("findGlintColor"),
                    marks,
                    d.color("caveCrateMarkColor"),
                    d.color("caveGlintTintColor"),
                    d.color("vaultMarkColor"),
                    d.color("heardMarkColor"),
                    d.color("heardTextColor"));
        }
    }

    /**
     * The wreck locator's panel (#1676): a title tab that names its key and, open, a dial and two lines under it.
     * Lengths are GUI pixels.
     *
     * @param dialPixels the dial's side, odd so the needle has a middle pixel
     * @param pad space between the panel's edge and what it holds
     * @param gap space between the dial and its lines, and between the panel and the scanner
     * @param cockpitDrop how far below the top of the cockpit's scanner bezel the panel's top sits, clear of the
     *     gauges' titles under the Ribbon
     * @param backColor the panel's face
     * @param frameColor the one-pixel frame round it
     * @param titleColor the title and its key
     * @param textColor the bearing, distance and depth
     * @param noneColor the lines that say no wreck is in reach
     * @param ringColor the dial's ring
     * @param aheadColor the tick at the top of the dial: the way the pod faces
     * @param needleColor the needle, toward the wreck
     */
    public record Locator(
            int dialPixels,
            int pad,
            int gap,
            int cockpitDrop,
            int backColor,
            int frameColor,
            int titleColor,
            int textColor,
            int noneColor,
            int ringColor,
            int aheadColor,
            int needleColor) {
        static Locator of(ThemeData d) {
            int dial = d.integer("locatorDialPixels", 7, 31);
            if (dial % 2 == 0) {
                throw d.conflict(
                        "the dial has an odd side, so the needle has a middle pixel, got " + dial, "locatorDialPixels");
            }
            return new Locator(
                    dial,
                    d.integer("locatorPad", 0, 10),
                    d.integer("locatorGap", 0, 20),
                    d.integer("locatorCockpitDrop", 0, 60),
                    d.color("locatorBackColor"),
                    d.color("locatorFrameColor"),
                    d.color("locatorTitleColor"),
                    d.color("locatorTextColor"),
                    d.color("locatorNoneColor"),
                    d.color("locatorRingColor"),
                    d.color("locatorAheadColor"),
                    d.color("locatorNeedleColor"));
        }
    }

    /**
     * The explored map (#2264). Its frames and its type are the terminals' ({@code theme/crt.json}).
     *
     * @param crosshairColor the crosshair, the place the three views share
     * @param crosshairPixels GUI pixels the crosshair's marks reach in from a view's edges
     * @param crosshairBoxPixels GUI pixels from the crosshair's middle to the box round it
     * @param shallowColor the shallowest open space in the view from above, at all depths
     * @param middleColor open space half way down
     * @param deepColor the deepest
     * @param rememberedShadeColor laid over what the map only remembers, so the scan of now stands out of it
     * @param scanColor the frame round the scan of now, and the line where it crosses another view
     * @param podAwayColor the hollow mark of a pod that is not in the level or cut shown, and its label
     * @param crewColor a crewmate's mark and name, and the outlines of tunnels only the crew knows
     * @param crewHatchColor the slanting lines over ground that only the crew explored
     * @param crewHatchPixels screen pixels from one of those lines to the next
     */
    public record Explored(
            int crosshairColor,
            int crosshairPixels,
            int crosshairBoxPixels,
            int shallowColor,
            int middleColor,
            int deepColor,
            int rememberedShadeColor,
            int scanColor,
            int podAwayColor,
            int crewColor,
            int crewHatchColor,
            int crewHatchPixels) {
        static Explored of(ThemeData d) {
            return new Explored(
                    d.color("mapCrosshairColor"),
                    d.integer("mapCrosshairPixels", 0, 40),
                    d.integer("mapCrosshairBoxPixels", 1, 20),
                    d.color("mapShallowColor"),
                    d.color("mapMiddleColor"),
                    d.color("mapDeepColor"),
                    d.color("mapRememberedShadeColor"),
                    d.color("mapScanColor"),
                    d.color("mapPodAwayColor"),
                    d.color("mapCrewColor"),
                    d.color("mapCrewHatchColor"),
                    d.integer("mapCrewHatchPixels", 2, 64));
        }
    }

    public static ScannerLook current() {
        return UiTheme.current().scanner();
    }

    public static ScannerLook of(ThemeData d) {
        Map<OreType, Integer> marks = new EnumMap<>(OreType.class);
        for (OreType type : OreType.values()) {
            marks.put(type, d.color(type.itemId().getPath() + "OreMarkColor"));
        }
        return new ScannerLook(
                d.integer("cellPixels", 1),
                d.integer("margin", 0),
                d.color("titleColor"),
                d.color("airColor"),
                d.color("outOfRangeColor"),
                d.color("outOfRangeLineColor"),
                d.color("rockColor"),
                d.color("oreColor"),
                d.color("goldOreColor"),
                d.color("lavaColor"),
                d.color("lavaNearColor"),
                d.color("gasColor"),
                d.color("rockShadeColor"),
                d.color("oreLiftColor"),
                d.color("goldOreLiftColor"),
                d.color("oreOutlineColor"),
                d.color("goldOreOutlineColor"),
                d.integer("oreOutlineMinPixels", 4),
                d.color("lavaTintColor"),
                d.color("lavaNearShadeColor"),
                d.color("gasTintColor"),
                d.color("podColor"),
                d.color("frameColor"),
                d.integer("oreMarkBelowPixels", 6),
                d.color("smallRockShadeColor"),
                marks,
                d.integer("rulerTickBlocks", 1),
                d.integer("rulerLabelBlocks", 1),
                d.integer("rulerLabelGapPixels", 0),
                d.integer("rulerTickPixels", 0),
                d.integer("rulerLabelTickPixels", 0),
                d.integer("rulerPodMarkPixels", 0),
                d.color("rulerTickColor"),
                d.color("rulerLabelColor"),
                d.color("rulerLabelBackColor"),
                d.color("rulerPodMarkColor"),
                d.integer("rockGrainLevels", 0, 32),
                Locator.of(d),
                Finds.of(d),
                Cavity.of(d),
                Explored.of(d));
    }
}
