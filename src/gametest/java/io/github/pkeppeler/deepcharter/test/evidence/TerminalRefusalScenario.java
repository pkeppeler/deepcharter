package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;

/**
 * Evidence scenario "terminal-refusal" for #2431: a press the server refuses, on four terminals' pages, the hangar's in
 * the narrowest GUI, where its line takes both rows.
 */
public class TerminalRefusalScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "terminal-refusal";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            OpenGround.prepare(context, server);
            BlockPos at = server.computeOnServer(RefusalScene::stage);
            UUID pod = server.computeOnServer(RefusalScene::charterWithAPod);
            context.waitTicks(20);

            RefusalScene.open(context, server, at, TerminalTypes.ORE_PROCESSOR, OreProcessorScreen.class);
            refused(context, "SELL ALL CARRIED CARGO", "There is no ore or find to sell", "ore-processor");

            RefusalScene.open(context, server, at, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);
            server.runOnServer(world -> RefusalScene.pod(world, pod)
                    .setPos(RefusalScene.pod(world, pod).position().add(0, 0, 30)));
            refused(context, "BUY TIER 1", "Park a pod of your charter at the terminal first", "upgrade-terminal");
            server.runOnServer(world -> RefusalScene.pod(world, pod)
                    .setPos(RefusalScene.pod(world, pod).position().add(0, 0, -30)));

            RefusalScene.open(context, server, at, TerminalTypes.FUEL_PUMP, FuelPumpScreen.class);
            server.runOnServer(RefusalScene::fillPack);
            refused(context, "TANK $", "Your inventory is full", "fuel-pump");

            // The default window's GUI scale of 2 makes this the 320 x 240 GUI, the narrowest there is.
            context.getInput().resizeWindow(640, 480);
            try {
                RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);
                refused(context, "RESTORE", "or write yours off", "hangar-320");
                context.setScreen(() -> null);
            } finally {
                context.getInput().resizeWindow(854, 480);
            }
        }
    }

    private void refused(ClientGameTestContext context, String button, String line, String name) {
        RefusalScene.press(context, button);
        RefusalScene.awaitRefusal(context, line);
        still(context, name);
    }
}
