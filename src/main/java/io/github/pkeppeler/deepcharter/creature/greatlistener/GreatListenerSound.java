package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * The Great Listener's sounds, and those of a charge on one of its nodes (#929). Each is played once, where it is
 * made; a volume over 1 is heard farther off, not louder: {@link #LAIR} carries over its lair and past it, {@link
 * #LEG} across it.
 */
final class GreatListenerSound {
    static final float LAIR = 4f;
    static final float LEG = 3f;

    private GreatListenerSound() {}

    /** It moves in the roof, and warns. */
    static void wake(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_GREAT_LISTENER_WAKE.event(), SoundSource.HOSTILE, LAIR, 1f);
    }

    /** Its legs come to stand. */
    static void stand(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_GREAT_LISTENER_STAND.event(), SoundSource.HOSTILE, LEG, 1f);
    }

    /** A leg hangs over the place where this rings. */
    static void lift(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_GREAT_LISTENER_LIFT.event(), SoundSource.HOSTILE, LEG, 1f);
    }

    /** It comes down there. */
    static void strike(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_GREAT_LISTENER_STRIKE.event(), SoundSource.HOSTILE, LEG, 1f);
    }

    /** A leg whose node has been blown folds. */
    static void fold(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_GREAT_LISTENER_FOLD.event(), SoundSource.HOSTILE, LEG, 1f);
    }

    /** One that lay folded comes up again. */
    static void rise(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_GREAT_LISTENER_RISE.event(), SoundSource.HOSTILE, LEG, 1f);
    }

    /** It has grown quiet, and its legs draw up. */
    static void draw(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_GREAT_LISTENER_DRAW.event(), SoundSource.HOSTILE, LEG, 1f);
    }

    /** It draws up into the roof for good. */
    static void leave(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_GREAT_LISTENER_LEAVE.event(), SoundSource.HOSTILE, LAIR, 1f);
    }

    /** A charge is set on a node. */
    static void set(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.DRILL_DYNAMITE.event(), SoundSource.HOSTILE, 1f, 1f);
    }

    /** And goes off. */
    static void blast(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.DRILL_PLASTIC.event(), SoundSource.HOSTILE, LAIR, 1f);
    }
}
