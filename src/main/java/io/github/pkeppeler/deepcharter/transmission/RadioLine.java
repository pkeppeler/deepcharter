package io.github.pkeppeler.deepcharter.transmission;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.Set;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

/**
 * What Hal Brennan says over the pod radio to whoever is driving (#2203), one line a moment, in the order the moments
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
    /** By ordinal. An ordinal no line has throws: the two ends are of different builds. */
    public static final StreamCodec<ByteBuf, RadioLine> STREAM_CODEC =
            ByteBufCodecs.VAR_INT.map(ordinal -> values()[ordinal], RadioLine::ordinal);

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

    /**
     * Whether it waits for the screen however long that takes: what Hal can say before a first dig, and the first ore.
     * The others are dropped once their moment is past.
     */
    public boolean waitsOut() {
        return switch (this) {
            case BOARD, DRIVE, DRILL, FIRST_ORE, DARK_TOWN, LIGHTS_ON -> true;
            case FLY, HARD_LANDING -> false;
        };
    }

    /** The lines still waiting for the screen whose moment is over once this one arrives. His hello is never one. */
    public Set<RadioLine> overtakes() {
        return switch (this) {
            case DRILL -> Set.of(DRIVE);
            case FIRST_ORE -> Set.of(DRILL);
            case LIGHTS_ON -> Set.of(DARK_TOWN);
            case BOARD, DRIVE, FLY, DARK_TOWN, HARD_LANDING -> Set.of();
        };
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
