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
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The sounds the client starts while a test listens, and which of them the sound engine still plays. The engine
 * reports a looping sound again every few ticks, for its subtitle: {@link #started} holds each instance once, {@link
 * #starts} every report. Close it to stop listening.
 */
public final class HeardSounds implements AutoCloseable {
    /**
     * One start the engine reported: the instance, the range it gave it (past it, a mono sound in the world is silent),
     * its pitch then, the wall clock, and where the player stood, if one was in the world.
     */
    public record Start(
            SoundInstance sound,
            float range,
            float pitch,
            long millis,
            @Nullable Vec3 player) {
        public Identifier id() {
            return sound.getIdentifier();
        }

        @Override
        public String toString() {
            return id() + " pitch " + pitch + " at " + millis;
        }
    }

    private final Predicate<SoundInstance> which;
    private final List<Start> starts = new CopyOnWriteArrayList<>();
    private final List<SoundInstance> started = new CopyOnWriteArrayList<>();
    private final Map<SoundInstance, Start> firstStarts = Collections.synchronizedMap(new IdentityHashMap<>());

    private final SoundEventListener listener;
    private final Runnable stop;

    private HeardSounds(Predicate<SoundInstance> which, Consumer<SoundEventListener> remove) {
        this.which = which;
        this.listener = (sound, events, range) -> heard(sound, range);
        this.stop = () -> remove.accept(listener);
    }

    private void heard(SoundInstance sound, float range) {
        if (!which.test(sound)) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        Start start =
                new Start(sound, range, sound.getPitch(), Util.getMillis(), player == null ? null : player.position());
        starts.add(start);
        if (firstStarts.putIfAbsent(sound, start) == null) {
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

    /** Every sound started since listening, each instance once, in order. */
    public List<SoundInstance> started() {
        return List.copyOf(started);
    }

    /** Every start reported since listening, in order, a loop's repeats included. */
    public List<Start> starts() {
        return List.copyOf(starts);
    }

    /** The first start of {@code sound}. */
    public Start startOf(SoundInstance sound) {
        Start start = firstStarts.get(sound);
        if (start == null) {
            throw new IllegalArgumentException(sound.getIdentifier() + " was not heard");
        }
        return start;
    }

    /** The sounds started since listening that the sound engine plays now. */
    public List<SoundInstance> playing(Minecraft client) {
        return playing(client, sound -> true);
    }

    /** The sounds {@code pick} picks, started since listening, that the sound engine plays now. */
    public List<SoundInstance> playing(Minecraft client, Predicate<SoundInstance> pick) {
        return started.stream()
                .filter(pick)
                .filter(client.getSoundManager()::isActive)
                .toList();
    }

    @Override
    public void close() {
        stop.run();
    }
}
