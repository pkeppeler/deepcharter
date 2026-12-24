package io.github.pkeppeler.deepcharter.client.waypoint;

/** Client entry point for the waypoints feature (#2289), called from DeepCharterClient. */
public final class WaypointClientInit {
    private WaypointClientInit() {}

    public static void init() {
        WaypointHud.init();
        ClientCrewWaypoints.init();
    }
}
