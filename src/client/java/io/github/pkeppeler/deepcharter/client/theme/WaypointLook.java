package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.theme.ThemeData;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * How the player's own waypoints look ({@code theme/waypoint.json}, #2289); what they share with the wreck's marker is
 * {@link MarkerLook}. Colours are ARGB, lengths are GUI pixels unless they are blocks.
 *
 * @param colors each mark's colour, which its shape goes with
 * @param columnAlpha how opaque the column over a place is, 0 to 255
 * @param columnEdgeColor the line down each side of the column, so it reads over light rock too
 * @param columnNearBlocks up to this far across, the column of a waypoint that is not followed is drawn in full
 * @param columnFarBlocks from this far across on it has none
 * @param lookPixels a waypoint this near the crosshair is the one looked at, and says its name
 * @param labelBlocks a waypoint this near the player says its name too
 * @param mostLabels at most this many do, besides the followed one and the one looked at
 * @param crewNameWidth the widest a marker names a crewmate's waypoint, the owner included, before its name is cut
 */
public record WaypointLook(
        Map<WaypointMark, Integer> colors,
        int columnAlpha,
        int columnEdgeColor,
        int columnNearBlocks,
        int columnFarBlocks,
        int lookPixels,
        int labelBlocks,
        int mostLabels,
        int crewNameWidth) {
    public WaypointLook {
        colors = Map.copyOf(colors);
    }

    public static WaypointLook current() {
        return UiTheme.current().waypoint();
    }

    public static WaypointLook of(ThemeData d) {
        Map<WaypointMark, Integer> colors = new EnumMap<>(WaypointMark.class);
        for (WaypointMark mark : WaypointMark.values()) {
            colors.put(mark, d.color(mark.getSerializedName() + "Color"));
        }
        int near = d.integer("columnNearBlocks", 0);
        int far = d.integer("columnFarBlocks", 1);
        if (far <= near) {
            throw d.conflict(
                    "columnFarBlocks must be more than columnNearBlocks, got " + far,
                    "columnFarBlocks",
                    "columnNearBlocks");
        }
        return new WaypointLook(
                colors,
                d.integer("columnAlpha", 32, 255),
                d.color("columnEdgeColor"),
                near,
                far,
                d.integer("lookPixels", 0, 200),
                d.integer("labelBlocks", 0),
                d.integer("mostLabels", 0, 10),
                d.integer("crewNameWidth", 40, 400));
    }

    public int color(WaypointMark mark) {
        return Objects.requireNonNull(colors.get(mark), "of() reads one for each mark");
    }

    /** How opaque the column over a place {@code across} blocks off is, 0 for none. */
    public int columnAlpha(int across) {
        double left = (double) (columnFarBlocks - across) / (columnFarBlocks - columnNearBlocks);
        return (int) Math.round(columnAlpha * Math.clamp(left, 0.0, 1.0));
    }
}
