package io.github.pkeppeler.deepcharter.creature.hush;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Sends clients what they draw of the Hush (#920): its ripples and its lobe. Only to those who could see it. */
final class HushSync {
    /** Ticks between two states of a lobe that moves. */
    static final int EVERY_TICKS = 2;

    /** Blocks across the floor within which a client is told: past the Quiet's fog from any side of the lobe. */
    private static final double NEAR = 96;

    /** The volume of what sounds up at the skin, which carries it 48 blocks: the skin hangs about 30 over a head. */
    static final float OVERHEAD = 3;

    /** Blocks within which two of one sound are heard as one on top of the other. */
    private static final double TOGETHER = 48;

    /** A sound that is still to be heard until game time {@code until}. */
    private record Playing(ResourceKey<Level> level, HushSound sound, Vec3 at, float volume, long until) {}

    private static final List<Playing> PLAYING = new ArrayList<>();

    private HushSync() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> PLAYING.clear());
        PayloadTypeRegistry.clientboundPlay().register(HushStatePayload.TYPE, HushStatePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(HushRipplePayload.TYPE, HushRipplePayload.CODEC);
    }

    static void ripple(ServerLevel level, HushEar.Noise noise) {
        send(level, noise.pos().x, noise.pos().z, new HushRipplePayload(noise.pos().x, noise.pos().z, (float)
                noise.loud()));
    }

    /**
     * Plays {@code sound} once for all who hear it: not again near there until it is over, however many people or blows
     * ask for it. Only a louder one, which says more, is played over a softer.
     */
    static void sound(ServerLevel level, HushSound sound, Vec3 at, float volume, float pitch) {
        long now = level.getGameTime();
        PLAYING.removeIf(played -> played.until() <= now);
        for (Playing played : PLAYING) {
            if (played.sound() == sound
                    && played.level().equals(level.dimension())
                    && played.volume() >= volume
                    && played.at().distanceToSqr(at) <= TOGETHER * TOGETHER) {
                return;
            }
        }
        PLAYING.add(new Playing(level.dimension(), sound, at, volume, now + sound.ticksAt(pitch)));
        level.playSound(null, at.x, at.y, at.z, sound.sound.event(), SoundSource.HOSTILE, volume, pitch);
    }

    static void lobe(ServerLevel level, UUID badger, HushShape.Lobe lobe) {
        send(level, lobe.x(), lobe.z(), new HushStatePayload(badger, lobe.x(), lobe.z(), (float) lobe.depth()));
    }

    private static void send(ServerLevel level, double x, double z, CustomPacketPayload payload) {
        for (ServerPlayer player : level.players()) {
            double dx = player.getX() - x;
            double dz = player.getZ() - z;
            if (dx * dx + dz * dz <= NEAR * NEAR
                    && HushShape.inQuiet(level, player.getBlockY())
                    && ServerPlayNetworking.canSend(player, payload.type())) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }
}
