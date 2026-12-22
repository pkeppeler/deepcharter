package io.github.pkeppeler.deepcharter.hangar;

/** Registers the hangar console and the derelict Mole's wiring. */
public final class HangarRegistry {
    private HangarRegistry() {}

    public static void register() {
        RetiredItems.register();
        HangarTerminal.register();
        Hangar.register();
    }
}
