package io.github.pkeppeler.deepcharter.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Clientbound: Hal says {@code line} now. */
public record RadioPayload(RadioLine line) implements CustomPacketPayload {
    public static final Type<RadioPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "radio"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RadioPayload> CODEC =
            RadioLine.STREAM_CODEC.map(RadioPayload::new, RadioPayload::line).cast();

    /** Registers the payload type. */
    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<RadioPayload> type() {
        return TYPE;
    }
}
