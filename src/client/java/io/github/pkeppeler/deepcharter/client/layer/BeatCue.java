package io.github.pkeppeler.deepcharter.client.layer;

import io.github.pkeppeler.deepcharter.layer.Beat;
import io.github.pkeppeler.deepcharter.layer.BeatTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;

/**
 * The beat of layer 7 (#2813), heard at the ears of everybody in the layer: the sound starts when the beat begins to
 * swell and strikes with it. The client works the time out itself ({@link Beat}).
 */
final class BeatCue {
    /** The number of the last beat played, so that a game time the server set back plays none twice. */
    private static long played = Long.MIN_VALUE;

    /** Ticks late that the sound may still start: a client's time jumps a tick or two when the server sets it. */
    private static final int LATE = 4;

    private BeatCue() {}

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(BeatCue::tick);
    }

    private static void tick(Minecraft client) {
        if (client.player == null || client.level == null || client.isPaused()) {
            return;
        }
        Beat.at(client.level, client.player.getBlockY())
                .filter(beat -> beat.until() <= BeatTuning.DEFAULT.swell()
                        && beat.until() > BeatTuning.DEFAULT.swell() - LATE
                        && beat.number() != played)
                .ifPresent(beat -> {
                    played = beat.number();
                    // sound-at-ears: the whole layer beats, and each client hears it for itself
                    client.getSoundManager()
                            .play(SimpleSoundInstance.forUI(DeepSound.AMBIENT_LAYER_7_BEAT.event(), 1.0f, 1.0f));
                });
    }
}
