package io.github.pkeppeler.deepcharter.creature.hush;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Clientbound: a noise has rippled the Hush's skin (#920).
 *
 * @param x    over what made it
 * @param z    over what made it
 * @param loud how loud it was, as {@link HushTuning.Noise}
 */
public record HushRipplePayload(double x, double z, float loud) implements CustomPacketPayload {
    public static final Type<HushRipplePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hush_ripple"));
    public static final StreamCodec<ByteBuf, HushRipplePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE,
            HushRipplePayload::x,
            ByteBufCodecs.DOUBLE,
            HushRipplePayload::z,
            ByteBufCodecs.FLOAT,
            HushRipplePayload::loud,
            HushRipplePayload::new);

    @Override
    public Type<HushRipplePayload> type() {
        return TYPE;
    }
}
