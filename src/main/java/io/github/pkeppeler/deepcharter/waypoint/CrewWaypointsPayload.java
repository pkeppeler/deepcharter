package io.github.pkeppeler.deepcharter.waypoint;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Clientbound: what of the waypoints is shared in the receiving player's charter (#2290), all of it each time.
 *
 * @param mine the ids of the player's own that they share
 * @param crew what the others share; empty while the player has no crew map
 */
public record CrewWaypointsPayload(List<Integer> mine, List<Shared> crew) implements CustomPacketPayload {
    public static final Type<CrewWaypointsPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "crew_waypoints"));

    public static final CrewWaypointsPayload NONE = new CrewWaypointsPayload(List.of(), List.of());

    /**
     * A crewmate's.
     *
     * @param owner the crewmate's name
     * @param waypoint as the crewmate has it, but for its id, which is its number in the charter, and for {@code
     *     shown}, which is false while the receiving player has hidden it for themselves
     */
    public record Shared(String owner, Waypoint waypoint) {
        private static final StreamCodec<ByteBuf, Shared> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Shared::owner, Waypoint.STREAM, Shared::waypoint, Shared::new);
    }

    public static final StreamCodec<ByteBuf, CrewWaypointsPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(WaypointState.MOST)),
            CrewWaypointsPayload::mine,
            Shared.CODEC.apply(ByteBufCodecs.list()),
            CrewWaypointsPayload::crew,
            CrewWaypointsPayload::new);

    @Override
    public Type<CrewWaypointsPayload> type() {
        return TYPE;
    }
}
