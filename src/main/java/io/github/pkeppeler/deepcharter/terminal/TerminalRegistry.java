package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.menu.MenuRefusalPayload;

/**
 * Registers the kit parts and terminal types (with their blocks, items and block entity), the slotted menus' refusal
 * payload, and the terminal's payloads.
 */
public final class TerminalRegistry {
    private TerminalRegistry() {}

    public static void register() {
        TerminalParts.register();
        TerminalTypes.register();
        MenuRefusalPayload.register();
        TerminalViewPayload.register();
        TerminalClosedPayload.register();
        TerminalOpenPayload.register();
        SeatedTerminalPayload.register();
        TerminalActionPayload.register();
        PowerMigrationNotice.init();
    }
}
