package io.github.pkeppeler.deepcharter.economy;

/** Server entry point for the economy, called from DeepCharter after every other feature. */
public final class EconomyInit {
    private EconomyInit() {}

    public static void init() {
        AccountCommands.init();
        Economy.freeze();
    }
}
