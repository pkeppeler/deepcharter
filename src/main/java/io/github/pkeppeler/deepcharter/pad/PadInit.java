package io.github.pkeppeler.deepcharter.pad;

/** The pads feature. */
public final class PadInit {
    private PadInit() {}

    public static void init() {
        PadRegistry.register();
        PadPlates.init();
        PadTerminals.init();
        PadCountdown.init();
    }
}
