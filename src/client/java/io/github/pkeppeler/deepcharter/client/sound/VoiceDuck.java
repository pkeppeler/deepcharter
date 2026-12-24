package io.github.pkeppeler.deepcharter.client.sound;

import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.sound.DroneShare;
import io.github.pkeppeler.deepcharter.sound.SoundTuning;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import org.jspecify.annotations.Nullable;

/**
 * Whether a voice or a terminal's hum asks the layer's drone to duck (#2304, ADR 0109). It keys on the sound the engine
 * plays and the player can hear, so a muted or refused one ducks nothing.
 *
 * <p>A transmission or a radio line sounds once and then types out, so its duck holds while it is on the screen, as
 * long as its arrival sound was heard by this player in this level.
 */
public final class VoiceDuck {
    /** The arrival sound last seen on screen, and who heard it where: null until the engine played it. */
    private static @Nullable SoundInstance voice;

    private static @Nullable LocalPlayer heardBy;
    private static @Nullable ClientLevel heardIn;
    private static float level;

    private VoiceDuck() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(VoiceDuck::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            forget(null);
            level = 0f;
        });
    }

    /** How far the duck is in, 0 to 1; read by {@code BiomeLoopDuckMixin} each drone tick. */
    public static float level() {
        return level;
    }

    private static void tick(Minecraft client) {
        // Both are asked every tick: a voice has to be seen playing while it does.
        boolean speaking = speaking(client);
        boolean humming = TerminalMusic.hum().filter(hum -> heard(client, hum)).isPresent();
        level = DroneShare.voiceLevel(SoundTuning.DEFAULT, level, speaking || humming);
    }

    private static boolean speaking(Minecraft client) {
        SoundInstance now = TransmissionOverlay.voice().orElse(null);
        if (now != voice) {
            forget(now);
        }
        if (now == null) {
            return false;
        }
        if (heardBy == null && heard(client, now)) {
            heardBy = client.player;
            heardIn = client.level;
        }
        // A screen holds the line still and unread (the death screen too), and a new player or level never heard it.
        return heardBy != null
                && heardBy == client.player
                && heardIn == client.level
                && heardBy.isAlive()
                && client.gui.screen() == null
                && audible(client, now);
    }

    private static void forget(@Nullable SoundInstance next) {
        voice = next;
        heardBy = null;
        heardIn = null;
    }

    private static boolean heard(Minecraft client, SoundInstance sound) {
        return client.getSoundManager().isActive(sound) && audible(client, sound);
    }

    private static boolean audible(Minecraft client, SoundInstance sound) {
        return client.options.getFinalSoundSourceVolume(sound.getSource()) > 0f;
    }
}
