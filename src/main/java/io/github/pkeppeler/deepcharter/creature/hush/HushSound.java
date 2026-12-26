package io.github.pkeppeler.deepcharter.creature.hush;

/** How long each of the Hush's sounds (#920) lasts, in ticks at its own pitch (test_hush.py measures the files). */
enum HushSound {
    RIPPLE(56),
    LOWER(96),
    HOLD(34),
    LET_GO(30),
    RECOIL(88),
    STRAND(26);

    private final int ticks;

    HushSound(int ticks) {
        this.ticks = ticks;
    }

    /** The ticks it lasts at {@code pitch}, which it has to itself: nobody hears two of one on top of each other. */
    int ticksAt(float pitch) {
        return (int) Math.ceil(ticks / pitch);
    }
}
