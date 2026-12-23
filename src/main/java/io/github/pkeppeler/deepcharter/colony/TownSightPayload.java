package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Clientbound: where the town is, for a world with a Haul Road (#2200), so the client can draw it on the horizon from
 * far past the chunks it holds. {@code powered} is true once the gate fuse is in, when its lamps show too.
 */
public record TownSightPayload(BlockPos centre, boolean powered) implements CustomPacketPayload {
    public static final Type<TownSightPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "town_sight"));
    static final StreamCodec<RegistryFriendlyByteBuf, TownSightPayload> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            TownSightPayload::centre,
            ByteBufCodecs.BOOL,
            TownSightPayload::powered,
            TownSightPayload::new);

    @Override
    public Type<TownSightPayload> type() {
        return TYPE;
    }
}
