package io.github.pkeppeler.deepcharter.client.continuity;

import net.minecraft.client.resources.sounds.SoundInstance;

/** Reaches {@link RecentSounds}' package-private filter for client tests. */
public final class RecentSoundsProbe {
    private RecentSoundsProbe() {}

    /** Whether the record (#1337) would count {@code sound}, already resolved, as something that happened to the person. */
    public static boolean isEvent(SoundInstance sound) {
        return RecentSounds.isEvent(sound);
    }
}
