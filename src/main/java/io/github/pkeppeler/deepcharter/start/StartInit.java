package io.github.pkeppeler.deepcharter.start;

import io.github.pkeppeler.deepcharter.layer.BadgerWreck;

/** Server entry point of the later starts, called from DeepCharter (#2345). */
public final class StartInit {
    private StartInit() {}

    public static void init() {
        BadgerWreck.handedOutWhen(server ->
                StartData.get(server).started().map(StartData.Started::badger).orElse(false));
        LaterStart.init();
        StartCommands.init();
    }
}
