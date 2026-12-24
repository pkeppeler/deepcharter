package io.github.pkeppeler.deepcharter.start;

/** Server entry point of the later starts, called from DeepCharter (#2345). */
public final class StartInit {
    private StartInit() {}

    public static void init() {
        LaterStart.init();
        StartCommands.init();
    }
}
