package io.github.pkeppeler.deepcharter.client.waypoint;

import io.github.pkeppeler.deepcharter.waypoint.CrewWaypointsPayload;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** The waypoints shared in the player's charter, as the server last said (#2290). Client thread only. */
final class ClientCrewWaypoints {
    private static final CrewWaypointsPayload NONE = new CrewWaypointsPayload(List.of(), List.of());

    private static CrewWaypointsPayload now = NONE;

    private ClientCrewWaypoints() {}

    static void init() {
        ClientPlayNetworking.registerGlobalReceiver(
                CrewWaypointsPayload.TYPE, (payload, context) -> now = payload);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> now = NONE);
    }

    static List<CrewWaypointsPayload.Shared> crews() {
        return now.crew();
    }

    /** Whether the player shares their own waypoint {@code id}. */
    static boolean isShared(int id) {
        return now.mine().contains(id);
    }
}
