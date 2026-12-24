package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Clientbound: a shift-click in the server's {@link PodMenu} of container {@code containerId} filled the typed slot
 * {@code slot} (a menu slot index), and {@code line} says so. The screen shows the line only while that slot is out of
 * view (#2365). The server builds it from what the slot gained, so it never claims a move that did not happen.
 */
public record PodMovedPayload(int containerId, int slot, Component line) implements CustomPacketPayload {
    public static final Type<PodMovedPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_moved"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PodMovedPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            PodMovedPayload::containerId,
            ByteBufCodecs.VAR_INT,
            PodMovedPayload::slot,
            ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC,
            PodMovedPayload::line,
            PodMovedPayload::new);

    /** Registers the payload type. Called once, by {@link PodMenu#init}. */
    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<PodMovedPayload> type() {
        return TYPE;
    }
}
