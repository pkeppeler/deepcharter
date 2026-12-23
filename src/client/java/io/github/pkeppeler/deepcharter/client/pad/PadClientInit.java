package io.github.pkeppeler.deepcharter.client.pad;

import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;

/** Client entry point for the pads (#2208), called from DeepCharterClient. */
public final class PadClientInit {
    private PadClientInit() {}

    public static void init() {
        TerminalScreens.register(PadRegistry.HOIST_HOUSE, PadScreen::new);
    }
}
