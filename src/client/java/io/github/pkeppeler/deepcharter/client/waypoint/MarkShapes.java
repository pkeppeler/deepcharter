package io.github.pkeppeler.deepcharter.client.waypoint;

import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;

/** The shape of each {@link WaypointMark}, made to be told apart at seven pixels a side. */
public final class MarkShapes {
    /** The near end of a column: a flat bar, so it is read as an end and not as the place. */
    static final PlaceMarker.Shape COLUMN_END = (dx, dy, half) -> dy == 0 && Math.abs(dx) <= half;

    private MarkShapes() {}

    public static PlaceMarker.Shape of(WaypointMark mark) {
        return switch (mark) {
            case DIAMOND -> (dx, dy, half) -> Math.abs(dx) + Math.abs(dy) <= half;
            case SQUARE -> (dx, dy, half) -> Math.max(Math.abs(dx), Math.abs(dy)) < half;
            case CIRCLE -> MarkShapes::isInCircle;
            case PLUS ->
                (dx, dy, half) ->
                        Math.min(Math.abs(dx), Math.abs(dy)) <= 1 && Math.max(Math.abs(dx), Math.abs(dy)) <= half;
            case HOURGLASS -> (dx, dy, half) -> Math.abs(dx) <= Math.abs(dy) && Math.abs(dy) <= half;
            case RING -> (dx, dy, half) -> isInCircle(dx, dy, half) && !isInCircle(dx, dy, half - 2);
            case FRAME ->
                (dx, dy, half) -> {
                    int out = Math.max(Math.abs(dx), Math.abs(dy));
                    return out <= half && out > half - 2;
                };
            case BARS -> (dx, dy, half) -> Math.abs(dx) <= half && Math.abs(dy) <= half && Math.abs(dy) > half - 2;
        };
    }

    private static boolean isInCircle(int dx, int dy, int half) {
        return dx * dx + dy * dy <= half * half + 1;
    }
}
