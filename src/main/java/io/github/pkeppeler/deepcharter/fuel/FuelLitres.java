package io.github.pkeppeler.deepcharter.fuel;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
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
 * @param litres above 0 and no more than a can holds; anything else is refused, from the disk and the wire too
 */
public record FuelLitres(float litres) {
    public static final int VERSION = 1;

    private static final Codec<Float> DISK = Codec.FLOAT.validate(
            litres -> fits(litres) ? DataResult.success(litres) : DataResult.error(() -> refusal(litres)));

    public static final MapCodec<FuelLitres> BODY = RecordCodecBuilder.mapCodec(instance ->
            instance.group(DISK.fieldOf("litres").forGetter(FuelLitres::litres)).apply(instance, FuelLitres::new));
    public static final StreamCodec<ByteBuf, FuelLitres> STREAM_CODEC =
            ByteBufCodecs.FLOAT.map(FuelLitres::new, FuelLitres::litres);

    public FuelLitres {
        if (!fits(litres)) {
            throw new IllegalArgumentException(refusal(litres));
        }
    }

    /** False for NaN too, which is neither above 0 nor up to anything. */
    private static boolean fits(float litres) {
        return litres > 0f && litres <= FuelTuning.DEFAULT.can().litres();
    }

    private static String refusal(float litres) {
        return "a can with fuel holds more than 0 and up to "
                + FuelTuning.DEFAULT.can().litres() + " L, got " + litres;
    }
}
