package io.github.pkeppeler.deepcharter.client.scanner.xray;

import java.util.Locale;

/** Which ore the 3D view shows (#2292): in ground scanned all round, all of it hides the tunnels. */
public enum XrayOre {
    ALL,
    /** What lies within about 8 blocks of open space. */
    NEAR,
    NONE;

    /** What a player sees who has never chosen. */
    public static final XrayOre FIRST = NEAR;

    public XrayOre next() {
        return values()[(ordinal() + 1) % values().length];
    }

    /** Its name in the settings file and the lang keys. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
