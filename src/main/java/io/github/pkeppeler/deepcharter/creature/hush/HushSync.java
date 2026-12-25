package io.github.pkeppeler.deepcharter.creature.hush;

import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Sends clients what they draw of the Hush (#920): its ripples and its lobe. Only to those who could see it. */
final class HushSync {
    /** Ticks between two states of a lobe that moves. */
    static final int EVERY_TICKS = 2;

    /** Blocks across the floor within which a client is told: past the Quiet's fog from any side of the lobe. */
    private static final double NEAR = 96;

    /** The volume of what sounds up at the skin, which carries it 48 blocks: the skin hangs about 30 over a head. */
    static final float OVERHEAD = 3;

    /** The volume of its flinch: softer, so that the recoil which may follow is played over it. */
    static final float FLINCH = 2;

    private HushSync() {}

    static void init() {
        PayloadTypeRegistry.clientboundPlay().register(HushStatePayload.TYPE, HushStatePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(HushRipplePayload.TYPE, HushRipplePayload.CODEC);
    }

    static void ripple(ServerLevel level, HushEar.Noise noise) {
        send(level, noise.pos().x, noise.pos().z, new HushRipplePayload(noise.pos().x, noise.pos().z, (float)
                noise.loud()));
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
