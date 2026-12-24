package io.github.pkeppeler.deepcharter.fuel;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * The litres of pump fuel in a {@link FuelCan}: a component set on the stack, and absent on an empty can. It is saved
 * as {@code deepcharter:fuel_litres}, versioned ({@value #VERSION}): a version this build cannot read is kept as it was
 * read, and the can reads as empty until it is filled again.
 *
 * @param litres above 0
 */
public record FuelLitres(float litres) {
    public static final int VERSION = 1;

    public static final MapCodec<FuelLitres> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.floatRange(0f, Float.MAX_VALUE).fieldOf("litres").forGetter(FuelLitres::litres))
            .apply(instance, FuelLitres::new));
    public static final StreamCodec<ByteBuf, FuelLitres> STREAM_CODEC =
            ByteBufCodecs.FLOAT.map(FuelLitres::new, FuelLitres::litres);
}
