package io.github.pkeppeler.deepcharter.handbook.placed;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Clientbound: the radio in MOLE-0117 crackles at {@code at} (#2760). A payload and no sound from the server, because
 * only the client knows whether a transmission plays or waits, and the radio keeps still for those.
 */
public record MoleRadioPayload(Vec3 at) implements CustomPacketPayload {
    public static final Type<MoleRadioPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "mole_radio"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MoleRadioPayload> CODEC =
            StreamCodec.composite(Vec3.STREAM_CODEC, MoleRadioPayload::at, MoleRadioPayload::new);

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    static void send(ServerPlayer player, Vec3 at) {
        if (ServerPlayNetworking.canSend(player, TYPE)) {
            ServerPlayNetworking.send(player, new MoleRadioPayload(at));
        }
    }

    @Override
    public Type<MoleRadioPayload> type() {
        return TYPE;
    }
}
