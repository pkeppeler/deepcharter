package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;

/**
 * Evidence scenario "terminal-refusal" for #2431: a press the server refuses, on the pages of five terminals and on the
 * hangar's two questions, four of the stills in the narrowest GUI.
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

            // The crew has lost two pods, and a crew mate brings one home between the two presses.
            server.runOnServer(world -> {
                PodEntity second = TestEntities.create(PodRegistry.POD, world.overworld());
                second.setPos(RefusalScene.pod(world, pod).position().add(0, 0, 6));
                PodComponents.register(second, RefusalScene.charter(world));
                world.overworld().addFreshEntity(second);
                second.damageHull(second.maxHull());
                RefusalScene.pod(world, pod)
                        .damageHull(RefusalScene.pod(world, pod).maxHull());
            });
            RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);
            RefusalScene.press(context, "WRITE OFF");
            narrow(context);
            RefusalScene.press(context, "WRITE OFF: $");
            // tick-wait: the server ignores a second press this soon after the first, as a double click
            context.waitTicks(HangarView.CONFIRM_DELAY_TICKS + 10);
            UUID asked = context.computeOnClient(client -> ((TerminalViewScreen) RefusalScene.screen(client))
                    .view()
                    .feature(HangarView.class)
                    .flatMap(HangarView::asked)
                    .orElseThrow()
                    .pod());
            String gone = server.computeOnServer(world -> {
                PodEntity home = RefusalScene.pod(world, asked);
                Wrecks.restore(home, home.maxHull());
                return RefusalScene.goneBeforeWriteOff(home);
            });
            refused(context, "CONFIRM: $", gone, "write-off-320");

            // The same for the scrap: the other wreck is restored while the question stands.
            RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);
            RefusalScene.press(context, "SCRAP");
            narrow(context);
            UUID offered = context.computeOnClient(client -> ((TerminalViewScreen) RefusalScene.screen(client))
                    .view()
                    .feature(HangarView.class)
                    .flatMap(view -> view.scrap().wreck().right())
                    .orElseThrow()
                    .pod());
            server.runOnServer(world -> {
                PodEntity home = RefusalScene.pod(world, offered);
                Wrecks.restore(home, home.maxHull());
            });
            refused(context, "SCRAP ", "restored", "scrap-320");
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
