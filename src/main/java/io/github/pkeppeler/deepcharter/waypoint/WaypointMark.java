package io.github.pkeppeler.deepcharter.waypoint;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.Locale;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;
import net.minecraft.util.StringRepresentable;

/**
 * What a waypoint's icon looks like (#2289): a shape with a colour of its own, picked as one, so that two waypoints are
 * told apart by more than colour. The cross is the wreck's and is none of these. A saved waypoint holds the name, so a
 * constant is never renamed; the client owns how each is drawn.
 */
public enum WaypointMark implements StringRepresentable {
    DIAMOND,
    SQUARE,
    CIRCLE,
    PLUS,
    HOURGLASS,
    RING,
    FRAME,
    BARS;

    public static final Codec<WaypointMark> CODEC = StringRepresentable.fromEnum(WaypointMark::values);
    public static final StreamCodec<ByteBuf, WaypointMark> STREAM = ByteBufCodecs.idMapper(
            ByIdMap.continuous(WaypointMark::ordinal, values(), ByIdMap.OutOfBoundsStrategy.WRAP),
            WaypointMark::ordinal);

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
