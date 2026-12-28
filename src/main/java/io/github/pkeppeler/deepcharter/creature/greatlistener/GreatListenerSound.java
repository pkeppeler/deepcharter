package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * The sounds of a charge on one of the Great Listener's nodes (#929). Each is played once, where it is made; a volume
 * over 1 is heard farther off, not louder: {@link #LAIR} carries over its lair and past it. Its own are still to come.
 */
final class GreatListenerSound {
    static final float LAIR = 4f;

    private GreatListenerSound() {}

    /** A charge is set on a node. */
    static void set(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.DRILL_DYNAMITE.event(), SoundSource.HOSTILE, 1f, 1f);
    }

    /** And goes off. */
    static void blast(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.DRILL_PLASTIC.event(), SoundSource.HOSTILE, LAIR, 1f);
    }
}
