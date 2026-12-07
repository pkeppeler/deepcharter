package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;

/**
 * The sound instances the client starts while a test listens, each once, in the order they started, and which of them
 * the sound engine still plays. The engine reports a looping sound again every few ticks, for its subtitle, so an
 * instance is counted by its identity. Close it to stop listening. Test code only.
 */
public final class HeardSounds implements AutoCloseable {
    private final Predicate<SoundInstance> which;
    private final List<SoundInstance> started = new CopyOnWriteArrayList<>();
    /** The range the engine gave each sound when it started it: past it, a mono sound in the world is silent. */
    private final Map<SoundInstance, Float> ranges = Collections.synchronizedMap(new IdentityHashMap<>());

    private final SoundEventListener listener;
    private final Runnable stop;

    private HeardSounds(Predicate<SoundInstance> which, Consumer<SoundEventListener> remove) {
        this.which = which;
        this.listener = (sound, events, range) -> heard(sound, range);
        this.stop = () -> remove.accept(listener);
    }

    private void heard(SoundInstance sound, float range) {
        if (which.test(sound) && ranges.putIfAbsent(sound, range) == null) {
            started.add(sound);
        }
    }

    /** Listens, from the test thread, for the sounds {@code which} picks. */
    public static HeardSounds listen(ClientGameTestContext context, Predicate<SoundInstance> which) {
        HeardSounds heard = new HeardSounds(
                which,
                listener ->
                        context.runOnClient(client -> client.getSoundManager().removeListener(listener)));
        context.runOnClient(client -> client.getSoundManager().addListener(heard.listener));
        return heard;
    }

    /** Listens, on the client thread, for the sounds {@code which} picks; close it on the client thread too. */
    public static HeardSounds listen(Minecraft client, Predicate<SoundInstance> which) {
        HeardSounds heard = new HeardSounds(which, client.getSoundManager()::removeListener);
        client.getSoundManager().addListener(heard.listener);
        return heard;
    }

    /** Whether {@code sound} is one of a pod's loops: its engine's or its rotor's. */
    public static boolean podLoop(SoundInstance sound) {
        String path = sound.getIdentifier().getPath();
        return sound.getIdentifier().getNamespace().equals(DeepCharter.MOD_ID)
                && (path.startsWith("pod.engine") || path.equals("pod.rotor"));
    }

    /** Every sound started since listening, in order. */
    public List<SoundInstance> started() {
        return List.copyOf(started);
    }

    /** The sounds started since listening that the sound engine plays now. */
    public List<SoundInstance> playing(Minecraft client) {
        return playing(client, sound -> true);
    }

    /** The sounds picked by {@code which}, started since listening, that the sound engine plays now. */
    public List<SoundInstance> playing(Minecraft client, Predicate<SoundInstance> which) {
        return started.stream()
                .filter(which)
                .filter(client.getSoundManager()::isActive)
                .toList();
    }

    /** The range the engine gave {@code sound} when it started it. */
    public float range(SoundInstance sound) {
        Float range = ranges.get(sound);
        if (range == null) {
            throw new IllegalArgumentException(sound.getIdentifier() + " was not heard");
        }
        return range;
    }

    @Override
    public void close() {
        stop.run();
    }
}
