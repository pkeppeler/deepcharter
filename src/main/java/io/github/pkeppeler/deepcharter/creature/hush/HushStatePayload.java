package io.github.pkeppeler.deepcharter.creature.hush;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Clientbound: the lobe one Hush draws down out of its skin (#920), sent every {@link HushSync#EVERY_TICKS} ticks while
 * it moves.
 *
 * @param badger the wreck it guards, which names the fight
 * @param x      its tip, across the floor
 * @param z      its tip, across the floor
 * @param depth  blocks the tip is under the resting skin; 0 when it is up
 */
public record HushStatePayload(UUID badger, double x, double z, float depth) implements CustomPacketPayload {
    public static final Type<HushStatePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hush_state"));
    public static final StreamCodec<ByteBuf, HushStatePayload> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC,
            HushStatePayload::badger,
            ByteBufCodecs.DOUBLE,
            HushStatePayload::x,
            ByteBufCodecs.DOUBLE,
            HushStatePayload::z,
            ByteBufCodecs.FLOAT,
            HushStatePayload::depth,
            HushStatePayload::new);

    @Override
    public Type<HushStatePayload> type() {
        return TYPE;
    }
}
