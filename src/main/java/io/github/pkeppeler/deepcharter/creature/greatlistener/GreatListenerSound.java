package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * The Great Listener's sounds (#929): the small ones', far lower. Each is played once, where it is made; a volume over
 * 1 is heard farther off, not louder. {@link #LAIR} carries over its lair and past it, the others to its far side.
 */
final class GreatListenerSound {
    static final float LAIR = 4f;
    static final float LEG = 3f;
    static final float OVER = 2f;

    private GreatListenerSound() {}

    /** It moves in the roof, and warns. */
    static void wakes(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_LISTENER_WAKE.event(), SoundSource.HOSTILE, LAIR, 0.5f);
    }

    /** A leg comes to stand. */
    static void stands(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_LISTENER_WALK.event(), SoundSource.HOSTILE, LEG, 0.5f);
    }

    /** A leg hangs over the place where this rings. */
    static void lifts(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_LISTENER_WAKE.event(), SoundSource.HOSTILE, OVER, 1f);
    }

    /** It comes down there. */
    static void strikes(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_LISTENER_CUT.event(), SoundSource.HOSTILE, OVER, 0.6f);
    }

    /** A charge is set on a node. */
    static void set(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.DRILL_DYNAMITE.event(), SoundSource.HOSTILE, 1f, 1f);
    }

    /** And goes off. */
    static void blast(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.DRILL_PLASTIC.event(), SoundSource.HOSTILE, LAIR, 1f);
    }

    /** The leg that it was on folds. */
    static void breaks(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_LISTENER_BREAK.event(), SoundSource.HOSTILE, OVER, 0.5f);
    }

    /** It draws up into the roof for good. */
    static void leaves(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_LISTENER_WAKE.event(), SoundSource.HOSTILE, LAIR, 0.4f);
    }
}
