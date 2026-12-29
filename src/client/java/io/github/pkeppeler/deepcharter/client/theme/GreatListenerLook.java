package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.theme.ThemeData;

/**
 * How the ring on the ground looks that a strike of the Great Listener draws before it falls ({@code
 * theme/great_listener.json}, #929). Colours are ARGB, widths blocks.
 *
 * @param edgeColor the ring on the edge of what the strike hits
 * @param edgeWidth how wide that is, inwards from the edge
 * @param closingColor the ring that closes on the middle, and is there as the strike falls
 * @param closingWidth how wide that is
 * @param flashColor what the whole of the place flashes in as it falls
 * @param flashTicks for how long
 */
public record GreatListenerLook(
        int edgeColor, double edgeWidth, int closingColor, double closingWidth, int flashColor, int flashTicks) {
    public static GreatListenerLook current() {
        return UiTheme.current().greatListener();
    }

    public static GreatListenerLook of(ThemeData d) {
        return new GreatListenerLook(
                d.color("edgeColor"),
                d.decimal("edgeWidth", 0.05, 2.0),
                d.color("closingColor"),
                d.decimal("closingWidth", 0.05, 2.0),
                d.color("flashColor"),
                d.integer("flashTicks", 1, 20));
    }
}
