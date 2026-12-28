package io.github.pkeppeler.deepcharter.sound;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Sounds that many people or blocks set off at once, played once for all who hear them (#2448): copies of one sound add
 * up, so four people warned in one tick would each hear four warnings, as loud as an alarm.
 */
public final class SpacedSounds {
    /** The gap that drops only the copies of one tick. */
    public static final int ONCE_A_TICK = 1;

    /** A sound this near one that still counts is a copy of it: half of how far a sound carries at volume 1. */
    private static final double REACH = 8;

    private record Played(ResourceKey<Level> level, DeepSound sound, Vec3 at, float volume, int until) {}

    private static final List<Played> PLAYED = new ArrayList<>();

    private SpacedSounds() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> PLAYED.clear());
    }

    /** Plays {@code sound} in the middle of {@code at}, unless it played near there within {@code gap} ticks. */
    public static void play(ServerLevel level, BlockPos at, DeepSound sound, float volume, float pitch, int gap) {
        if (due(level, Vec3.atCenterOf(at), sound, 1f, gap)) {
            level.playSound(null, at, sound.event(), SoundSource.BLOCKS, volume, pitch);
        }
    }

    /** Plays {@code sound} at {@code from}, moving with it, unless it played near there in this tick. */
    public static void play(ServerLevel level, Entity from, DeepSound sound, SoundSource source) {
        if (due(level, from.position(), sound, 1f, ONCE_A_TICK)) {
            level.playSound(null, from, sound.event(), source, 1f, 1f);
        }
    }

    /**
     * Plays {@code sound} at {@code at}, unless it played within {@code gap} ticks near enough to be heard with it,
     * which is further the louder it is. Only a louder one, which says more, plays over a softer.
     */
    // const-param: the source is the volume slider a sound sits on, and a block's is not a creature's
    public static void play(
            ServerLevel level, Vec3 at, DeepSound sound, SoundSource source, float volume, float pitch, int gap) {
        if (due(level, at, sound, volume, gap)) {
            level.playSound(null, at.x, at.y, at.z, sound.event(), source, volume, pitch);
        }
    }

    /**
     * Events over one file are copies: the crust crumbles a block with the sound of its squeeze, on the same pulse, and
     * the Hush tightens with the creak it closed with.
     */
    private static DeepSound heardAs(DeepSound sound) {
        if (sound == DeepSound.GRAIN_CRUMBLE) {
            return DeepSound.GRAIN_SQUEEZE;
        }
        return sound == DeepSound.CREATURE_HUSH_TIGHTEN ? DeepSound.CREATURE_HUSH_HOLD : sound;
    }

    private static boolean due(ServerLevel level, Vec3 at, DeepSound played, float volume, int gap) {
        DeepSound sound = heardAs(played);
        double reach = REACH * Math.max(1, volume);
        int now = level.getServer().getTickCount();
        PLAYED.removeIf(past -> now >= past.until());
        for (Played near : PLAYED) {
            if (near.sound() == sound
                    && near.level().equals(level.dimension())
                    && near.volume() >= volume
                    && near.at().distanceToSqr(at) <= reach * reach) {
                return false;
            }
        }
        PLAYED.add(new Played(level.dimension(), sound, at, volume, now + gap));
        return true;
    }
}
