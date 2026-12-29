package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.theme.ThemeData;

/**
 * The lamp that burns on MOLE-0117 ({@code theme/mole_lamp.json}, #2760), as it is seen through the dark of Black
 * Water.
 *
 * @param color the light round the flame, ARGB
 * @param coreColor the flame itself
 * @param size half of the flame's width, in blocks
 * @param halo how far the light reaches round it, in blocks
 * @param haloAlpha how strong that is at the flame, 0 to 255
 * @param farthest blocks from which it is seen, at most; it fades in over the last few
 */
public record MoleLampLook(int color, int coreColor, double size, double halo, int haloAlpha, double farthest) {
    public static MoleLampLook current() {
        return UiTheme.current().moleLamp();
    }

    public static MoleLampLook of(ThemeData d) {
        return new MoleLampLook(
                d.color("color"),
                d.color("coreColor"),
                d.decimal("size", 0.01, 1),
                d.decimal("halo", 0.01, 4),
                d.integer("haloAlpha", 0, 255),
                d.decimal("farthest", 1, 64));
    }
}
