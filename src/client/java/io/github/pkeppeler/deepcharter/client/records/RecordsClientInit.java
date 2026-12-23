package io.github.pkeppeler.deepcharter.client.records;

import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.records.RecordsTerminal;

/** Client entry point for the charters' records, called from DeepCharterClient (#2207). */
public final class RecordsClientInit {
    private RecordsClientInit() {}

    public static void init() {
        TerminalScreens.register(RecordsTerminal.TYPE, RecordsScreen::new);
    }
}
