package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Serverbound: the player opened the explored map, looking at {@code at}, or closed it. The answer is always the
 * sender's own map, so a client can ask for nobody else's.
 */
public record ExploredViewPayload(boolean open, BlockPos at) implements CustomPacketPayload {
    public static final Type<ExploredViewPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "explored_view"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ExploredViewPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            ExploredViewPayload::open,
            BlockPos.STREAM_CODEC,
            ExploredViewPayload::at,
            ExploredViewPayload::new);

    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
        ServerPlayNetworking.registerGlobalReceiver(
                TYPE, (payload, context) -> ExploredMaps.view(context.player(), payload));
    }

    @Override
    public Type<ExploredViewPayload> type() {
        return TYPE;
    }
}
