package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.TerminalPodSwitchClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Evidence scenario "terminal-pod-switch" for #1657: two of the charter's pods are parked at a fuel pump. The screen
 * names the nearer one in its header switch and shows its tank; a press on the switch moves the pump to the other pod,
 * and the tank line follows.
 */
public class TerminalPodSwitchScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 45;
    private static final int HOLD_FRAMES = 8;

    @Override
    protected String name() {
        return "terminal-pod-switch";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TerminalPodSwitchClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(TerminalPodSwitchClientTest::setUp);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
            ClientWait.screen(context, FuelPumpScreen.class);
            String first = "POD " + scene.nearSerial() + "  1/2 >";
            TerminalPodSwitchClientTest.awaitSwitch(context, first);
            FuelPumpScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, FuelPumpScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !screen.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            hold(context);
            screenshot(context, "switch-own-pod");

            context.clickScreenButton(first);
            TerminalPodSwitchClientTest.awaitSwitch(context, "POD " + scene.farSerial() + "  2/2 >");
            hold(context);
            screenshot(context, "switch-other-pod");
            context.setScreen(() -> null);
        }
    }

    /** Clears the toasts (the setup's repaired pump completes a handbook step), then lets the screen settle. */
    private void hold(ClientGameTestContext context) {
        context.runOnClient(client -> client.gui.toastManager().clear());
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
