package io.github.pkeppeler.deepcharter.transmission;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.Set;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;
import net.minecraft.util.StringRepresentable;

/**
 * What Hal Brennan says over the radio of a player's first pod (#2203), one line a moment, in the order the moments
 * are met. The text is in the lang fragment under {@link #bodyKey()}, and canon in {@code docs/lore/transmissions.md}.
 * He carries voice, never an instruction.
 */
public enum RadioLine implements StringRepresentable {
    BOARD("board"),
    DRIVE("drive"),
    DRILL("drill"),
    FIRST_ORE("ore"),
    FLY("fly"),
    DARK_TOWN("dark_town"),
    LIGHTS_ON("lights_on"),
    HARD_LANDING("hard_landing");

    public static final Codec<RadioLine> CODEC = StringRepresentable.fromEnum(RadioLine::values);
    public static final StreamCodec<ByteBuf, RadioLine> STREAM_CODEC = ByteBufCodecs.idMapper(
            ByIdMap.continuous(RadioLine::ordinal, values(), ByIdMap.OutOfBoundsStrategy.ZERO), RadioLine::ordinal);

    private final String serializedName;

    RadioLine(String serializedName) {
        this.serializedName = serializedName;
    }

    @Override
    public String getSerializedName() {
        return serializedName;
    }

    /** The lang key of the line's text. */
    public String bodyKey() {
        return "deepcharter.transmission.radio." + serializedName;
    }

    /** The earlier moments that have passed once this one is met: their lines are never said. */
    public Set<RadioLine> passes() {
        return switch (this) {
            case BOARD, DRIVE, DARK_TOWN, LIGHTS_ON, HARD_LANDING -> Set.of();
            case DRILL -> Set.of(DRIVE);
            case FIRST_ORE, FLY -> Set.of(DRIVE, DRILL);
        };
    }
}
