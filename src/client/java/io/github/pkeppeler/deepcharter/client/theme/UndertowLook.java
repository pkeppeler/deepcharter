package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.theme.ThemeData;

/**
 * How the Undertow looks where it shows ({@code theme/undertow.json}, #922): on the navigator's scope, and in the silt
 * that goes with its water. Colours are ARGB.
 *
 * @param edgeColor  the outline of its body in the last ping
 * @param fillColor  the weave inside the outline
 * @param ghostColor its outline in the ping before
 * @param mouthColor the brackets round its mouth, where a charge should go: no ore's colour and no mark's
 * @param siltColor  a mote of the silt
 * @param siltMotes  motes a tick round the camera at the water's full pull
 * @param siltReach  blocks from the camera within which motes start
 */
public record UndertowLook(
        int edgeColor, int fillColor, int ghostColor, int mouthColor, int siltColor, int siltMotes, int siltReach) {
    public static UndertowLook current() {
        return UiTheme.current().undertow();
    }

    public static UndertowLook of(ThemeData d) {
        return new UndertowLook(
                d.color("edgeColor"),
                d.color("fillColor"),
                d.color("ghostColor"),
                d.color("mouthColor"),
                d.color("siltColor"),
                d.integer("siltMotes", 0, 40),
                d.integer("siltReach", 2, 32));
    }
}
