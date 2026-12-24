package io.github.pkeppeler.deepcharter.economy;

import net.minecraft.resources.Identifier;

/**
 * A thing with a price (#2315, ADR 0229): what a charter is paid for ({@link Gain}) or pays for ({@link Cost}). {@link
 * Economy} makes and holds every one, and only an entry makes the {@link Income} or {@link Price} that a charter's
 * account takes. The progression model reads the same entries, and its tests fail on one that it has no place for.
 */
public sealed interface EconomyEntry permits Gain, Cost {
    Identifier id();

    /** What one is worth, in whole dollars above 0. */
    long dollars();
}
