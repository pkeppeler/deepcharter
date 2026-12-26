package io.github.pkeppeler.deepcharter.sound;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Plays a sound to one player and to no one else. */
public final class SoundPackets {
    private SoundPackets() {}

    public static void playTo(ServerPlayer player, DeepSound sound) {
        playTo(player, sound, SoundSource.PLAYERS);
    }

    /** As {@link #playTo(ServerPlayer, DeepSound)}, in the volume slider of {@code source}. */
    public static void playTo(ServerPlayer player, DeepSound sound, SoundSource source) {
        playTo(player, sound, source, 1f);
    }

    /** As {@link #playTo(ServerPlayer, DeepSound, SoundSource)}, at {@code pitch}. */
    public static void playTo(ServerPlayer player, DeepSound sound, SoundSource source, float pitch) {
        if (player.connection == null) {
            return;
        }
        Holder<SoundEvent> event = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound.event());
        // sound-at-ears: the packet goes to that player alone, bound to them
        player.connection.send(new ClientboundSoundEntityPacket(
                event, source, player, 1f, pitch, player.getRandom().nextLong()));
    }

    /** Plays {@code sound} at {@code at} for {@code player} alone. */
    public static void playAt(ServerPlayer player, DeepSound sound, SoundSource source, Vec3 at) {
        if (player.connection == null) {
            return;
        }
        Holder<SoundEvent> event = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound.event());
        player.connection.send(new ClientboundSoundPacket(
                event, source, at.x, at.y, at.z, 1f, 1f, player.getRandom().nextLong()));
    }

    /** Stops a sound that {@link #playTo} started, wherever it has got to. */
    static void stopFor(ServerPlayer player, DeepSound sound) {
        if (player.connection == null) {
            return;
        }
        player.connection.send(new ClientboundStopSoundPacket(sound.event().location(), SoundSource.PLAYERS));
    }
}
