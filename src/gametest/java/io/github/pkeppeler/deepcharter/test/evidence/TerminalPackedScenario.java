package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.DoneScene;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Evidence scenario "terminal-packed" for #2587: the repair station and the Company Store after three purchases, at
 * the default window and in the narrowest GUI. It presses and waits a fixed time, so that it records the same pages on
 * a build where they say nothing.
 */
public class TerminalPackedScenario extends EvidenceScenario {
    /** Long enough for the server's answer and the page's line to type. */
    private static final int ANSWERED = 60;

    @Override
    protected String name() {
        return "terminal-packed";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            DoneScene.Places places = DoneScene.stage(context, server);

            RefusalScene.open(context, server, places.pump(), TerminalTypes.REPAIR_STATION, RepairStationScreen.class);
            RefusalScene.press(context, "SUPPLIES");
            threeOf(context, "BUY QUANTUM TELEPORTER", "station");
            RefusalScene.open(
                    context, server, places.processor(), TerminalTypes.COMPANY_STORE, RepairStationScreen.class);
            threeOf(context, "BUY HULL NANOBOTS MK 1", "store");
            context.setScreen(() -> null);
        }
    }

    private void threeOf(ClientGameTestContext context, String button, String name) {
        for (int purchase = 0; purchase < 3; purchase++) {
            RefusalScene.press(context, button);
            context.waitTicks(ANSWERED);
        }
        still(context, name);
        context.runOnClient(client -> RefusalScene.screen(client).resize(320, 240));
        context.waitTicks(ANSWERED);
        still(context, name + "-320");
        context.runOnClient(client -> RefusalScene.screen(client)
                .resize(
                        client.getWindow().getGuiScaledWidth(),
                        client.getWindow().getGuiScaledHeight()));
    }
}
