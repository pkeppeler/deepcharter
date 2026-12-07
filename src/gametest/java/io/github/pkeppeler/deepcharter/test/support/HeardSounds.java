package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.List;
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
 * The sounds the client starts while a test listens. The engine reports a looping sound again every few ticks:
 * {@link #started} holds each instance once, {@link #starts} every report.
 */
public final class HeardSounds implements AutoCloseable {
    /** One start the engine reported, with the range it gave the sound, its pitch then and where the player stood. */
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

    private final SoundEventListener listener;
    private final Consumer<SoundEventListener> remove;

    private HeardSounds(Predicate<SoundInstance> which, Consumer<SoundEventListener> remove) {
        this.which = which;
        this.listener = (sound, events, range) -> heard(sound, range);
        this.remove = remove;
    }

    private void heard(SoundInstance sound, float range) {
        if (!which.test(sound)) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        Start start =
                new Start(sound, range, sound.getPitch(), Util.getMillis(), player == null ? null : player.position());
        boolean first = firstStart(sound) == null;
        // Start before instance: a test thread reading started() then startOf() always finds the start.
        starts.add(start);
        if (first) {
            started.add(sound);
        }
    }

    private @Nullable Start firstStart(SoundInstance sound) {
        for (Start start : starts) {
            if (start.sound() == sound) {
                return start;
            }
        }
        return null;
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

    /** The mod's sounds whose path starts with {@code pathPrefix}. */
    public static Predicate<SoundInstance> ofMod(String pathPrefix) {
        return sound -> sound.getIdentifier().getNamespace().equals(DeepCharter.MOD_ID)
                && sound.getIdentifier().getPath().startsWith(pathPrefix);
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
        Start start = firstStart(sound);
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
        remove.accept(listener);
    }
}
