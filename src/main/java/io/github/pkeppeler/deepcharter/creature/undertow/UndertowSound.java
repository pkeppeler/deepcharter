package io.github.pkeppeler.deepcharter.creature.undertow;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * The Undertow's sounds (#922). Each is played once, where it is made; a volume over 1 is heard farther off, not
 * louder. {@link #LAIR} carries across its waters, {@link #SHAPE} from where it lies to the crew it circles.
 */
final class UndertowSound {
    static final float LAIR = 5f;
    static final float SHAPE = 3f;

    private UndertowSound() {}

    /** It turns over in the deep water. */
    static void stir(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_UNDERTOW_STIR.event(), SoundSource.HOSTILE, LAIR, 1f);
    }

    /** It lies still, and the water begins to go. */
    static void draw(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_UNDERTOW_DRAW.event(), SoundSource.HOSTILE, SHAPE, 1f);
    }

    /** It closes round a pod. */
    static void coil(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.CREATURE_UNDERTOW_COIL.event(), SoundSource.HOSTILE, 1f, 1f);
    }

    /** Its coils take a bite of a hull. */
    static void crush(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.CREATURE_UNDERTOW_CRUSH.event(), SoundSource.HOSTILE, 1f, 1f);
    }

    /** A coil parts. */
    static void cut(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.CREATURE_UNDERTOW_CUT.event(), SoundSource.HOSTILE, 1f, 1f);
    }

    /** A charge has hurt it. */
    static void hurt(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_UNDERTOW_HURT.event(), SoundSource.HOSTILE, SHAPE, 1f);
    }

    /** It throws the water. */
    static void thrown(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_UNDERTOW_THROW.event(), SoundSource.HOSTILE, SHAPE, 1f);
    }

    /** A pod the water threw strikes rock. */
    static void wall(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.CREATURE_UNDERTOW_WALL.event(), SoundSource.HOSTILE, 1f, 1f);
    }

    /** It goes down for good. */
    static void sink(ServerLevel level, Vec3 at) {
        level.playSound(
                null, at.x, at.y, at.z, DeepSound.CREATURE_UNDERTOW_SINK.event(), SoundSource.HOSTILE, LAIR, 1f);
    }
}
