package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.theme.ThemeData;

/**
 * How the Hush's membrane looks ({@code theme/hush.json}, #920): its skin is drawn at the brightness these numbers
 * give it, as the Quiet has no light of its own up there, and its veins over it.
 *
 * @param skin the colour the skin's texture is multiplied by at full brightness; its alpha is ignored
 * @param skinRest the brightness of the resting skin where it hangs level, 0 to 1
 * @param foldShade how much of that a skin on edge loses, 0 to 1, so that the folds read
 * @param skinRipple the brightness a ripple's crest adds to the skin
 * @param blockLight the brightness each level of block light under the skin adds to it
 * @param vein the colour of the veins; its alpha is ignored
 * @param veinRest how strongly the resting veins show, 0 to 1
 * @param veinFold what a skin on edge adds to that
 */
public record HushLook(
        int skin,
        double skinRest,
        double foldShade,
        double skinRipple,
        double blockLight,
        int vein,
        double veinRest,
        double veinFold) {
    public static HushLook current() {
        return UiTheme.current().hush();
    }

    public static HushLook of(ThemeData d) {
        return new HushLook(
                d.color("skin") | 0xFF000000,
                d.decimal("skinRest", 0.0, 1.0),
                d.decimal("foldShade", 0.0, 1.0),
                d.decimal("skinRipple", 0.0, 2.0),
                d.decimal("blockLight", 0.0, 0.1),
                d.color("vein") | 0xFF000000,
                d.decimal("veinRest", 0.0, 1.0),
                d.decimal("veinFold", 0.0, 1.0));
    }
}
