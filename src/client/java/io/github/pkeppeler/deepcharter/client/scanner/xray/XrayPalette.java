package io.github.pkeppeler.deepcharter.client.scanner.xray;

import it.unimi.dsi.fastutil.bytes.ByteList;
import it.unimi.dsi.fastutil.ints.IntList;

/**
 * What each number in a cube is to the 3D view (#2292), by the number; number 0 is a block never seen. It is fixed once
 * made, so another thread may read it.
 *
 * @param codes one of the codes below for each number
 * @param marks for a number whose code is {@link #ORE}, {@link #GAS} or {@link #FIND}, its place in {@code colours}
 * @param colours the colours of the marks, ARGB
 */
public record XrayPalette(ByteList codes, ByteList marks, IntList colours) {
    public static final byte UNKNOWN = 0;
    public static final byte ROCK = 1;

    /** Ore: a bright point, where the player has ore shown. */
    public static final byte ORE = 2;

    /** Gas: a point whatever ore is shown. */
    public static final byte GAS = 3;

    /** A find: a point that shows from any distance. */
    public static final byte FIND = 4;

    /** The codes from here on are drawn as shapes: each a surface where it ends. */
    public static final byte TUNNEL = 5;

    public static final byte CAVE = 6;
    public static final byte CREW = 7;
    public static final byte LAVA = 8;

    /** Never a block's: the edge of the known ground where it ends in open space, and not in rock. */
    static final byte OPEN_END = 9;

    /** Whether it is drawn as a point, whose colour the palette has. */
    public static boolean isPoint(int code) {
        return code == ORE || code == GAS || code == FIND;
    }

    static boolean isDug(int code) {
        return code == TUNNEL || code == CREW;
    }

    static boolean isShape(int code) {
        return code >= TUNNEL;
    }
}
