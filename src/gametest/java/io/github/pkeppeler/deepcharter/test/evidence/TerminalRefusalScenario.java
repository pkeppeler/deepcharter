package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;

/**
 * Evidence scenario "terminal-refusal" for #2431: a press the server refuses, on the pages of five terminals and the
 * write-off's, three of them in the narrowest GUI.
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
            RefusalScene.open(context, server, at, ContractTerminal.TYPE, ContractScreen.class);
            narrow(context);
            // The name field is empty.
            refused(context, "FOUND CHARTER", "A charter name cannot be blank or too long", "contract-320");
            context.setScreen(() -> null);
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

            RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);
            narrow(context);
            refused(context, "RESTORE", "or write yours off", "hangar-320");

            // The pod is lost, and neither the bay nor the ground before it has a place for the bare one.
            server.runOnServer(world -> {
                RefusalScene.pod(world, pod)
                        .damageHull(RefusalScene.pod(world, pod).maxHull());
                HangarPods.fill(world, false);
                HangarPods.fill(world, true);
            });
            RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);
            RefusalScene.press(context, "WRITE OFF: $");
            narrow(context);
            RefusalScene.press(context, "WRITE OFF: $");
            // tick-wait: the server ignores a second press this soon after the first, as a double click
            context.waitTicks(HangarView.CONFIRM_DELAY_TICKS + 10);
            refused(context, "CONFIRM: $", "No room in or before the bay", "write-off-320");
            context.setScreen(() -> null);
        }
    }

    /** The narrowest GUI there is, laid out in the corner of the frame. */
    private static void narrow(ClientGameTestContext context) {
        context.runOnClient(client -> RefusalScene.screen(client).resize(320, 240));
    }

    private void refused(ClientGameTestContext context, String button, String line, String name) {
        RefusalScene.press(context, button);
        RefusalScene.awaitRefusal(context, line);
        still(context, name);
    }
}
