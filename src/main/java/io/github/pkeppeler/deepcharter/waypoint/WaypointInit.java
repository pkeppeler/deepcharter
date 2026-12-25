package io.github.pkeppeler.deepcharter.waypoint;

/** Server entry point for the waypoints feature (#2289), called from DeepCharter. */
public final class WaypointInit {
    private WaypointInit() {}

    public static void init() {
        Waypoints.register();
        CrewWaypoints.register();
    }
}
