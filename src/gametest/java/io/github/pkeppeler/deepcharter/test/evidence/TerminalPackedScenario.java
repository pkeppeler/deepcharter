package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.DoneScene;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Evidence scenario "terminal-packed" for #2587: the repair station and the Company Store after three purchases, at
 * the default window and in a window whose GUI is the narrowest, then the pump after its reserve tank and after a can
 * the account could only part fill. It presses and waits a fixed time, so that it records the same pages on a build
 * where they say nothing.
 */
public class TerminalPackedScenario extends EvidenceScenario {
    /** Long enough for the server's answer and the page's line to type. */
    private static final int ANSWERED = 60;

    /** A window of this size is a GUI of 320 x 240, at the automatic scale 2. */
    private static final int NARROW_WIDTH = 640;

    private static final int NARROW_HEIGHT = 480;
    /** What the account keeps for the can: 4 litres at the colony's price. */
    private static final long SHORT = 4L * FuelTuning.DEFAULT.pricePerLitre();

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

            int width = context.computeOnClient(client -> client.getWindow().getScreenWidth());
            int height = context.computeOnClient(client -> client.getWindow().getScreenHeight());
            context.getInput().resizeWindow(NARROW_WIDTH, NARROW_HEIGHT);
            RefusalScene.open(context, server, places.pump(), TerminalTypes.FUEL_PUMP, FuelPumpScreen.class);
            pressAndWait(context, "TANK $");
            resizedStill(context, "pump-reserve-tank-320");
            server.runOnServer(world -> {
                Inventory pack = RefusalScene.player(world).getInventory();
                pack.clearContent();
                pack.add(new ItemStack(FuelRegistry.FUEL_CAN));
                CharterId charter = RefusalScene.charter(world);
                long account =
                        Charters.findOrThrow(world, charter).orElseThrow().account();
                TestMoney.spend(world, charter, account - SHORT);
            });
            context.waitTicks(ANSWERED);
            pressAndWait(context, "FILL CAN");
            resizedStill(context, "pump-can-part-filled-320");
            context.getInput().resizeWindow(width, height);
            context.setScreen(() -> null);
        }
    }

    private void threeOf(ClientGameTestContext context, String button, String name) {
        for (int purchase = 0; purchase < 3; purchase++) {
            pressAndWait(context, button);
        }
        still(context, name);
        int width = context.computeOnClient(client -> client.getWindow().getScreenWidth());
        int height = context.computeOnClient(client -> client.getWindow().getScreenHeight());
        context.getInput().resizeWindow(NARROW_WIDTH, NARROW_HEIGHT);
        context.waitTicks(ANSWERED);
        resizedStill(context, name + "-320");
        context.getInput().resizeWindow(width, height);
        context.waitTicks(ANSWERED);
    }

    private static void pressAndWait(ClientGameTestContext context, String button) {
        RefusalScene.press(context, button);
        context.waitTicks(ANSWERED);
    }
}
