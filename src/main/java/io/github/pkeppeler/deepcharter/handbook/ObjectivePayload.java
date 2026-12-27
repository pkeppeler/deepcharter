package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** The receiving player's objective line, or none to show. */
public record ObjectivePayload(Optional<ObjectiveLine> line) implements CustomPacketPayload {
    public static final Type<ObjectivePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "objective_line"));

    private static final StreamCodec<RegistryFriendlyByteBuf, ObjectiveLine> LINE = StreamCodec.composite(
            ComponentSerialization.STREAM_CODEC,
            ObjectiveLine::text,
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC),
            ObjectiveLine::target,
            ByteBufCodecs.optional(ByteBufCodecs.VAR_INT),
            ObjectiveLine::eighth,
            ObjectiveLine::new);

    public static final StreamCodec<RegistryFriendlyByteBuf, ObjectivePayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.optional(LINE), ObjectivePayload::line, ObjectivePayload::new);

    @Override
    public Type<ObjectivePayload> type() {
        return TYPE;
    }
}
