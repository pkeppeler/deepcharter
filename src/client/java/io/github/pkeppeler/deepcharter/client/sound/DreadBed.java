package io.github.pkeppeler.deepcharter.client.sound;

import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.DreadLevel;
import io.github.pkeppeler.deepcharter.sound.SoundTuning;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

/**
 * The Retained's dread bed (#1450): one loop per client while a figure holds this player or the pod they ride, at the
 * level {@link DreadLevel} sets. Why it works this way: ADR 0109.
 */
public final class DreadBed {
    /** Ticks a started bed may take to show up in the sound engine before it counts as dropped. */
    private static final int START_GRACE_TICKS = 3;

    private static @Nullable Bed playing;
    /** Ticks the current grip has lasted, 0 when nothing holds: read once a tick, for the start and the bed's level. */
    private static int heldTicks;

    private DreadBed() {}

    public static void init() {
        ClientTickEvents.START_CLIENT_TICK.register(DreadBed::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            playing = null;
            heldTicks = 0;
        });
    }

    private static void tick(Minecraft client) {
        heldTicks = held(client) ? heldTicks + 1 : 0;
        Bed bed = playing;
        // The engine can drop a loop without stopping it (SoundManager.stop() at a level change or a death), and it may
        // decline one: a bed it does not play is gone, as vanilla's MusicManager reads it.
        if (bed != null
                && (bed.isStopped()
                        || (++bed.ageTicks > START_GRACE_TICKS
                                && !client.getSoundManager().isActive(bed)))) {
            playing = null;
        }
        if (playing == null && heldTicks > 0) {
            Bed started = new Bed();
            playing = started;
            client.getSoundManager().play(started);
        }
    }

    private static boolean held(Minecraft client) {
        LocalPlayer player = client.player;
        return player != null && client.level != null && LamplessFigure.holds(client.level, player);
    }

    /** The share of its volume the layer's drone keeps now; read by {@code BiomeLoopDuckMixin} each drone tick. */
    public static float droneGain() {
        Bed bed = playing;
        float level = bed == null || bed.isStopped() ? 0f : bed.level();
        float audible = Minecraft.getInstance().options.getFinalSoundSourceVolume(SoundSource.HOSTILE);
        return DreadLevel.droneGain(SoundTuning.DEFAULT, level, audible);
    }

    private static final class Bed extends AbstractTickableSoundInstance {
        private int ageTicks;

        private Bed() {
            super(DeepSound.CREATURE_RETAINED_DREAD.event(), SoundSource.HOSTILE, RandomSource.create());
            this.looping = true;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
            this.volume = 0f;
        }

        /** The bed starts at volume 0 and rises; vanilla would drop a silent sound without playing it. */
        @Override
        public boolean canStartSilent() {
            return true;
        }

        /** The bed's own level, 0 to 1, before the sounds.json volume that {@code getVolume} multiplies in. */
        private float level() {
            return volume;
        }

        @Override
        public void tick() {
            volume = DreadLevel.next(SoundTuning.DEFAULT, volume, heldTicks);
            if (heldTicks == 0 && volume == 0f) {
                stop();
            }
        }
    }
}
