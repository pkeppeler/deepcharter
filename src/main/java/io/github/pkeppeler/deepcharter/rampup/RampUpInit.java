package io.github.pkeppeler.deepcharter.rampup;

/** Server entry point of the ramp-up measurement, called from DeepCharter (#2199). */
public final class RampUpInit {
    private RampUpInit() {}

    public static void init() {
        RampUp.init();
        RampUpCommands.init();
    }
}
