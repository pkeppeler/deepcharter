package io.github.pkeppeler.deepcharter.test.support;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.resources.sounds.SoundInstance;

/**
 * The sound instances stopped one by one ({@code SoundManager.stop(SoundInstance)}) while a test listens, recorded by
 * {@code SoundManagerStopProbeMixin}. A stop is seen when it is asked for, not when the engine lets the channel go, so
 * a test can tell a stopped sound from a short one that ended by itself. Inert unless a test listens. Test code only.
 */
public final class StoppedSounds implements AutoCloseable {
    private static final List<SoundInstance> STOPPED = new CopyOnWriteArrayList<>();
    private static volatile boolean listening;

    private StoppedSounds() {}

    /** Starts recording, from empty, until the returned handle is closed. */
    public static StoppedSounds listen() {
        STOPPED.clear();
        listening = true;
        return new StoppedSounds();
    }

    /** Called by the mixin for every stop of one instance. */
    public static void record(SoundInstance sound) {
        if (listening) {
            STOPPED.add(sound);
        }
    }

    /** True when {@code sound} has been asked to stop since {@link #listen}. */
    public boolean stopped(SoundInstance sound) {
        return STOPPED.contains(sound);
    }

    @Override
    public void close() {
        listening = false;
        STOPPED.clear();
    }
}
