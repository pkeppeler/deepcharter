package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.DoneScene;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.item.ItemStack;

/**
 * Evidence scenario "terminal-done" for #2534: what a page shows after a press that worked, at the hangar console, the
 * ore processor and the fuel pump, the parts moved and the restore also in the narrowest GUI. It presses and waits a
 * fixed time, so that it records the same pages on a build where they say nothing.
 */
public class TerminalDoneScenario extends EvidenceScenario {
    /** Long enough for the server's answer and the page's line to type. */
    private static final int ANSWERED = 60;

    @Override
    protected String name() {
        return "terminal-done";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            DoneScene.Places places = DoneScene.stage(context, server);

            DoneScene.open(context, places.console());
            pressed(context, "MOVE", "move-parts");
            context.runOnClient(client -> RefusalScene.screen(client).resize(320, 240));
            context.waitTicks(ANSWERED);
            still(context, "move-parts-320");
            DoneScene.open(context, places.console());
            pressed(context, "TUG: ", "tug");

            server.runOnServer(world -> RefusalScene.pod(world, places.mole())
                    .damageHull(RefusalScene.pod(world, places.mole()).maxHull()));
            DoneScene.open(context, places.console());
            context.runOnClient(client -> RefusalScene.screen(client).resize(320, 240));
            pressed(context, "RESTORE: ", "restore-320");

            RefusalScene.open(
                    context, server, places.processor(), TerminalTypes.ORE_PROCESSOR, OreProcessorScreen.class);
            pressed(context, "PRESS CRATE", "press-crate");
            // A sale, and the press after it.
            server.runOnServer(world ->
                    RefusalScene.player(world).getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), 3)));
            DoneScene.open(context, places.processor());
            RefusalScene.press(context, "SELL ALL CARRIED CARGO");
            context.waitTicks(ANSWERED);
            pressed(context, "SELL ALL CARRIED CARGO", "sold-twice");

            RefusalScene.open(context, server, places.pump(), TerminalTypes.FUEL_PUMP, FuelPumpScreen.class);
            pressed(context, "TANK $", "reserve-tank");
            context.setScreen(() -> null);
        }
    }

    private void pressed(ClientGameTestContext context, String button, String name) {
        RefusalScene.press(context, button);
        context.waitTicks(ANSWERED);
        still(context, name);
    }
}
