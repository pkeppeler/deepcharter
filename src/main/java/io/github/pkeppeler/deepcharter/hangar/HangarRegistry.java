package io.github.pkeppeler.deepcharter.hangar;

/** Registers the hangar console and the founding Mole's wiring. */
public final class HangarRegistry {
    private HangarRegistry() {}

    public static void register() {
        HangarTerminal.register();
        Hangar.register();
    }
}
