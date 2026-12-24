package io.github.pkeppeler.deepcharter.fuel;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.function.Function;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * The litres of pump fuel in a {@link FuelCan}: a component set on the stack, and absent on an empty can. It is saved
 * as {@code deepcharter:fuel_litres}, versioned ({@value #VERSION}): a version this build cannot read is kept as it was
 * read, and the can reads as empty until it is filled again.
 *
 * @param litres above 0 and no more than a can holds; code and the wire refuse anything else
 */
public record FuelLitres(float litres) {
    public static final int VERSION = 1;

    /** A can saved fuller than a can holds now, from before its size was tuned down, is read as full. */
    private static final Codec<Float> DISK = Codec.FLOAT.comapFlatMap(
            litres -> litres > 0f && Float.isFinite(litres)
                    ? DataResult.success(
                            Math.min(litres, FuelTuning.DEFAULT.can().litres()))
                    : DataResult.error(() -> refusal(litres)),
            Function.identity());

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
