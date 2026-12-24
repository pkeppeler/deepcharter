package io.github.pkeppeler.deepcharter.waypoint;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Serverbound: what the sender asks for their own waypoints (#2289). It names no player, so nobody can reach another's.
 */
public record WaypointRequestPayload(Request request) implements CustomPacketPayload {
    public static final Type<WaypointRequestPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "waypoint_request"));

    /** One thing asked for. */
    public sealed interface Request {}

    /** A new waypoint at {@code spot}. */
    public record Add(String name, WaypointMark mark, Waypoint.Spot spot) implements Request {
        private static final StreamCodec<ByteBuf, Add> CODEC = StreamCodec.composite(
                Waypoint.NAME_STREAM,
                Add::name,
                WaypointMark.STREAM,
                Add::mark,
                Waypoint.Spot.STREAM,
                Add::spot,
                Add::new);
    }

    /** Another name or icon for one. */
    public record Change(int id, String name, WaypointMark mark) implements Request {
        private static final StreamCodec<ByteBuf, Change> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Change::id,
                Waypoint.NAME_STREAM,
                Change::name,
                WaypointMark.STREAM,
                Change::mark,
                Change::new);
    }

    public record Remove(int id) implements Request {
        private static final StreamCodec<ByteBuf, Remove> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Remove::id, Remove::new);
    }

    public record Show(int id, boolean shown) implements Request {
        private static final StreamCodec<ByteBuf, Show> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Show::id, ByteBufCodecs.BOOL, Show::shown, Show::new);
    }

    /** Follow one, or with no id the player's own wreck. */
    public record Follow(Optional<Integer> id) implements Request {
        private static final StreamCodec<ByteBuf, Follow> CODEC =
                StreamCodec.composite(ByteBufCodecs.optional(ByteBufCodecs.VAR_INT), Follow::id, Follow::new);
    }

    public static final StreamCodec<ByteBuf, WaypointRequestPayload> CODEC = ByteBufCodecs.BYTE
            .<Request>dispatch(
                    request -> switch (request) {
                        case Add _ -> (byte) 0;
                        case Change _ -> (byte) 1;
                        case Remove _ -> (byte) 2;
                        case Show _ -> (byte) 3;
                        case Follow _ -> (byte) 4;
                    },
                    kind -> switch (kind) {
                        case 0 -> Add.CODEC;
                        case 1 -> Change.CODEC;
                        case 2 -> Remove.CODEC;
                        case 3 -> Show.CODEC;
                        case 4 -> Follow.CODEC;
                        default -> throw new IllegalArgumentException("no waypoint request has the kind " + kind);
                    })
            .map(WaypointRequestPayload::new, WaypointRequestPayload::request);

    @Override
    public Type<WaypointRequestPayload> type() {
        return TYPE;
    }
}
