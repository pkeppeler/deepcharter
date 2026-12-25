package io.github.pkeppeler.deepcharter.creature.hush;

import io.github.pkeppeler.deepcharter.sound.DeepSound;

/** The Hush's sounds (#920), each with the ticks its file lasts at its own pitch (test_hush.py measures them). */
enum HushSound {
    RIPPLE(DeepSound.CREATURE_HUSH_RIPPLE, 56),
    LOWER(DeepSound.CREATURE_HUSH_LOWER, 96),
    HOLD(DeepSound.CREATURE_HUSH_HOLD, 34),
    LET_GO(DeepSound.CREATURE_HUSH_LET_GO, 30),
    RECOIL(DeepSound.CREATURE_HUSH_RECOIL, 88),
    STRAND(DeepSound.CREATURE_HUSH_STRAND, 26);

    final DeepSound sound;
    private final int ticks;

    HushSound(DeepSound sound, int ticks) {
        this.sound = sound;
        this.ticks = ticks;
    }

    /** The ticks it lasts at {@code pitch}. */
    int ticksAt(float pitch) {
        return (int) Math.ceil(ticks / pitch);
    }
}
