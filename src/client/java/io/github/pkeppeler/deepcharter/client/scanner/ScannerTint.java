package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.layer.RockTint;

/**
 * The arithmetic the scanner map tints a rock cell's texture with (#1551): the colour of the rock's depth
 * ({@link RockTint}), rounded so the tile cache stays small, and multiplied into the texture channel by channel.
 */
public final class ScannerTint {
    /** The alpha byte of an opaque ARGB colour: a mask, not a colour. */
    private static final int ALPHA = 255 << 24;

    private ScannerTint() {}

    /**
     * {@code rgb} with each channel rounded to a multiple of 4 (255 kept), so the tile cache holds a bounded number of
     * tints.
     */
    public static int quantise(int rgb) {
        int result = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            result |= Math.min(255, ((((rgb >> shift) & 0xFF) + 2) >> 2) << 2) << shift;
        }
        return result;
    }

    /**
     * {@code argb} with each colour channel multiplied by the same channel of {@code tint} over 255, its alpha kept.
     */
    public static int multiply(int argb, int tint) {
        if (tint == RockTint.NEUTRAL) {
            return argb;
        }
        int result = argb & ALPHA;
        for (int shift = 0; shift <= 16; shift += 8) {
            result |= ((((argb >> shift) & 0xFF) * ((tint >> shift) & 0xFF) + 127) / 255) << shift;
        }
        return result;
    }
}
