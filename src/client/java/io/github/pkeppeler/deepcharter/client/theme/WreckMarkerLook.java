package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.theme.ThemeData;

/**
 * What is the wreck's own in its marker ({@code theme/wreck_marker.json}, #2262); the rest is {@link MarkerLook}.
 *
 * @param color the icon and name of the marker to the player's own wreck, ARGB
 */
public record WreckMarkerLook(int color) {
    public static WreckMarkerLook current() {
        return UiTheme.current().wreckMarker();
    }

    public static WreckMarkerLook of(ThemeData d) {
        return new WreckMarkerLook(d.color("color"));
    }
}
