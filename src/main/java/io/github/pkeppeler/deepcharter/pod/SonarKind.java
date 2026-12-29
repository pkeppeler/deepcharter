package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

/**
 * What a sonar echo claims to be (SPEC section 8). It is the navigator's reading, not the truth: a gas pocket far off reads as an empty
 * cave, and a still thing reads as ore. A creature's signature (#924) picks one of these, so a new creature adds no kind.
 * The one exception is {@link #NODE}: a crew has to find four of them among more ore than a ping returns.
 */
public enum SonarKind implements StringRepresentable {
    /** A dense return: ore, or something standing still. */
    ORE("ore"),
    /** A pocket of gas, resolved only near the pod. */
    GAS("gas"),
    /** Open space. Beyond {@link SonarTuning#gasResolveBlocks()} a gas pocket reads as this too. */
    CAVE("cave"),
    /** Something that moved. */
    MOVED("moved"),
    /** A node in a leg of the Great Listener (#929): it is told from ore, and never cut from a ping for it. */
    NODE("node");

    public static final Codec<SonarKind> CODEC = StringRepresentable.fromEnum(SonarKind::values);
    public static final StreamCodec<ByteBuf, SonarKind> STREAM =
            ByteBufCodecs.idMapper(i -> values()[i], SonarKind::ordinal);

    private final String id;

    SonarKind(String id) {
        this.id = id;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    /** Lower sorts first when a ping has more echoes than it returns: nodes, what moves, ore, gas, then open space. */
    int rank() {
        return switch (this) {
            case NODE -> 0;
            case MOVED -> 1;
            case ORE -> 2;
            case GAS -> 3;
            case CAVE -> 4;
        };
    }
}
