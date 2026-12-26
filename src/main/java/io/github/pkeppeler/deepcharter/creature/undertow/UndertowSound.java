package io.github.pkeppeler.deepcharter.creature.undertow;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** The Undertow's sounds (#922): which, and how far each carries. A volume over 1 is heard farther off, not louder. */
enum UndertowSound {
    /** It turns over in the deep water, heard all over its lair. */
    STIR(DeepSound.CREATURE_UNDERTOW_STIR, 4),
    /** It lies still and the water begins to go. */
    DRAW(DeepSound.CREATURE_UNDERTOW_DRAW, 2),
    COIL(DeepSound.CREATURE_UNDERTOW_COIL, 1),
    CUT(DeepSound.CREATURE_UNDERTOW_CUT, 1),
    HURT(DeepSound.CREATURE_UNDERTOW_HURT, 3),
    THROW(DeepSound.CREATURE_UNDERTOW_THROW, 2),
    WALL(DeepSound.CREATURE_UNDERTOW_WALL, 1),
    SINK(DeepSound.CREATURE_UNDERTOW_SINK, 4);

    private final DeepSound sound;
    private final float volume;

    UndertowSound(DeepSound sound, float volume) {
        this.sound = sound;
        this.volume = volume;
    }

    void at(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, sound.event(), SoundSource.HOSTILE, volume, 1f);
    }
}
