package io.github.pkeppeler.deepcharter.client.sound;

import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerSigns;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.Player;

/** The Singing Halls' chime (#929): a charter that has driven the Great Listener off hears it no more. */
public final class HallsSilence {
    private HallsSilence() {}

    /** Whether {@code sound}, which the place {@code player} is in would play now, is left out for them. */
    public static boolean leavesOut(Player player, SoundEvent sound) {
        return sound == DeepSound.AMBIENT_LAYER_5_CHIME.event()
                && GreatListenerSigns.of(player).silent()
                && GreatListenerSigns.isInTheHalls(player.level(), player.position());
    }
}
