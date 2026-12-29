package io.github.pkeppeler.deepcharter.client.sound;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

/**
 * The Great Listener's fight (#929) is the loudest place that a person stands in on foot, and lasts longer than a
 * suit's air. While the suit warns that it runs out, what sounds in the fight starts lower, so that the warning is
 * heard over it. Whoever sits in a pod loses no air, and hears all of it over their drill as ever.
 */
public final class AirDuck {
    /** What is left of a sound's volume. */
    static final float SHARE = 0.5f;

    private static final List<Identifier> LOUD = List.of(
                    DeepSound.CREATURE_GREAT_LISTENER_WAKE,
                    DeepSound.CREATURE_GREAT_LISTENER_STAND,
                    DeepSound.CREATURE_GREAT_LISTENER_LIFT,
                    DeepSound.CREATURE_GREAT_LISTENER_STRIKE,
                    DeepSound.CREATURE_GREAT_LISTENER_FOLD,
                    DeepSound.CREATURE_GREAT_LISTENER_RISE,
                    DeepSound.CREATURE_GREAT_LISTENER_DRAW,
                    DeepSound.CREATURE_GREAT_LISTENER_LEAVE,
                    DeepSound.DRILL_PLASTIC)
            .stream()
            .map(sound -> sound.event().location())
            .toList();

    private AirDuck() {}

    /** The share of its volume at which {@code sound} starts now, as {@code source}: no other charge is one of them. */
    public static float share(Identifier sound, SoundSource source) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null
                        && source == SoundSource.HOSTILE
                        && LOUD.contains(sound)
                        && Versioned.readable(player, SuitRegistry.SUIT)
                                .filter(SuitState::isLow)
                                .isPresent()
                ? SHARE
                : 1f;
    }
}
