package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.menu.MenuRefusalPayload;
import io.github.pkeppeler.deepcharter.menu.SlottedMenu;
import io.github.pkeppeler.deepcharter.terminal.TerminalClosedPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Opens the terminal screen when the server sends a terminal view, and shows a slotted menu's refusal the server sends.
 */
public final class TerminalClientRegistry {
    private TerminalClientRegistry() {}

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(TerminalViewPayload.TYPE, (payload, context) -> {
            if (payload.view().opens()) {
                TerminalPresses.opened();
            } else {
                TerminalPresses.answered();
            }
            TerminalScreens.show(payload.view());
        });
        ClientPlayNetworking.registerGlobalReceiver(TerminalClosedPayload.TYPE, (payload, context) -> {
            TerminalPresses.answered();
            TerminalScreens.close(payload.pos());
        });
        ClientPlayNetworking.registerGlobalReceiver(MenuRefusalPayload.TYPE, (payload, context) -> {
            if (context.player().containerMenu instanceof SlottedMenu menu
                    && menu.containerId == payload.containerId()) {
                menu.refusedByServer(payload.reason());
            }
        });
    }
}
