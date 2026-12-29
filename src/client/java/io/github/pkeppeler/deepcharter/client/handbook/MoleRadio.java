package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.handbook.placed.MoleRadioPayload;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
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
 * The radio in MOLE-0117 (#2760): one round of crackles where it lies, some seconds apart and louder the nearer the
 * player is, so that they can turn toward it. The server says when a round begins. It keeps still while a transmission
 * or Hal's radio plays or waits, and crackles after it, if the player is still near.
 */
public final class MoleRadio {
    /** Over 1 a sound carries farther: so it is heard, faint, from as far off as it starts for. */
    private static final float VOLUME = 3f;
    /** Lower than a pod's own line ever is when it breaks up, which is the same crackle ({@code SignalDecayCue}). */
    private static final float PITCH = 0.55f;

    /** The crackles of a round, and the ticks between two. */
    private static final int CRACKLES = 5;

    private static final int APART = 60;

    private static @Nullable Vec3 place;
    private static int left;
    private static int rest;

    private MoleRadio() {}

    static void register() {
        ClientPlayNetworking.registerGlobalReceiver(MoleRadioPayload.TYPE, (payload, context) -> start(payload.at()));
        ClientTickEvents.END_CLIENT_TICK.register(MoleRadio::tick);
        ClientDisconnect.onLeave("mole radio", () -> place = null);
    }

    private static void start(Vec3 at) {
        place = at;
        left = CRACKLES;
        rest = 0;
    }

    private static void tick(Minecraft client) {
        Vec3 at = place;
        if (at == null || client.player == null || client.isPaused() || --rest > 0 || TransmissionOverlay.isBusy()) {
            return;
        }
        if (left-- == 0
                || !client.player.position().closerThan(at, PlacedNotesTuning.DEFAULT.hearBlocks())
                || ClientNotes.entries().stream().anyMatch(note -> note.id().equals(PlacedNote.MOLE.id()))) {
            place = null;
            return;
        }
        rest = APART;
        client.getSoundManager()
                .play(new SimpleSoundInstance(
                        DeepSound.POD_MOLE_RADIO.event(),
                        SoundSource.NEUTRAL,
                        VOLUME,
                        PITCH,
                        RandomSource.create(),
                        at.x,
                        at.y,
                        at.z));
    }
}
