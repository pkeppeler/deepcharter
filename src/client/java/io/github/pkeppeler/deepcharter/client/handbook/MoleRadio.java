package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.handbook.placed.MoleRadioPayload;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The radio in MOLE-0117 (#2760): a crackle where it lies. It keeps still while a transmission or Hal's radio plays or
 * waits, and crackles after it, if the player is still near.
 */
public final class MoleRadio {
    /** Over 1 a sound carries farther: so it is heard, faint, from as far off as it starts for. */
    private static final float VOLUME = 2f;

    private static @Nullable Vec3 waiting;

    private MoleRadio() {}

    static void register() {
        ClientPlayNetworking.registerGlobalReceiver(
                MoleRadioPayload.TYPE, (payload, context) -> waiting = payload.at());
        ClientTickEvents.END_CLIENT_TICK.register(MoleRadio::tick);
        ClientDisconnect.onLeave("mole radio", () -> waiting = null);
    }

    private static void tick(Minecraft client) {
        Vec3 at = waiting;
        if (at == null || client.player == null || TransmissionOverlay.isBusy()) {
            return;
        }
        waiting = null;
        if (client.player.position().closerThan(at, PlacedNotesTuning.DEFAULT.hearBlocks())) {
            client.getSoundManager()
                    .play(new SimpleSoundInstance(
                            DeepSound.POD_SIGNAL_CRACKLE.event(),
                            SoundSource.NEUTRAL,
                            VOLUME,
                            1f,
                            RandomSource.create(),
                            at.x,
                            at.y,
                            at.z));
        }
    }
}
