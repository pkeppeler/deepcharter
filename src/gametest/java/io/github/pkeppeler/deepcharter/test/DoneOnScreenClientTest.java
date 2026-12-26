package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DoneScene;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * #2534: a press that worked is read on the page it was made on, in the page's own colour, where nothing else on the
 * page shows it: parts moved, a tug, a restore, salvage crates and a purchase. The line is not on the action bar
 * too, a crew mate's money does not wipe it, and the next press replaces it. A page closed before the answer comes
 * leaves it to the action bar.
 */
public class DoneOnScreenClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            DoneScene.Places places = DoneScene.stage(context, server);
            String mole = serial(server, places, false);
            String prospector = serial(server, places, true);

            DoneScene.open(context, places.console());
            pressSays(context, "MOVE", "Moved to " + prospector + ": DRILL, HULL");
            require(
                    line(context).contains("Back to " + mole + ": DRILL")
                            && line(context).contains("Over cap on " + prospector + ": HULL"),
                    "the line should say which pod each part went to: " + line(context));
            theNarrowPageSaysTheShortForm(context, mole, prospector);
            crewMoneyKeepsTheLine(context, server, "Moved to " + prospector);
            // The next press replaces it.
            pressSays(context, "TUG: ", "a tow cable is in its hold");
            require(
                    !line(context).contains("Moved to"),
                    "the next press should replace the line, the page says " + line(context));

            server.runOnServer(world -> RefusalScene.pod(world, places.mole())
                    .damageHull(RefusalScene.pod(world, places.mole()).maxHull()));
            DoneScene.open(context, places.console());
            pressSays(context, "RESTORE: ", mole + " restored for $");

            RefusalScene.open(
                    context, server, places.processor(), TerminalTypes.ORE_PROCESSOR, OreProcessorScreen.class);
            pressSays(context, "PRESS CRATE", "Salvage crates made: ");
            require(line(context).contains("Left: "), "the line should say what spoil is left: " + line(context));

            RefusalScene.open(context, server, places.pump(), TerminalTypes.FUEL_PUMP, FuelPumpScreen.class);
            pressSays(context, "TANK $", "Reserve Fuel Tank packed. You hold 1. Use it in the pilot's seat.");

            aPurchaseSaysWhatIsHeld(context, server, places);

            aClosedPageLeavesItToTheActionBar(context, places);
            aPageOpenedSinceThePressDoesNotSayIt(context, places);
            anAnswerIsNotDrawnOnAPageThatPressedSince(context, places);
            aPageOpenedSinceThePressStillSaysARefusal(context, places);
            context.setScreen(() -> null);
        }
    }

    /**
     * #2587: each purchase says what was packed and how many are held, and a second press replaces the line with the
     * new count. The narrowest GUI says it whole.
     */
    private static void aPurchaseSaysWhatIsHeld(
            ClientGameTestContext context, TestServerContext server, DoneScene.Places places) {
        RefusalScene.open(context, server, places.pump(), TerminalTypes.REPAIR_STATION, RepairStationScreen.class);
        RefusalScene.press(context, "SUPPLIES");
        for (int held = 1; held <= 3; held++) {
            pressSays(context, "BUY QUANTUM TELEPORTER", "Quantum Teleporter packed. You hold " + held + ".");
        }
        require(
                !line(context).contains("You hold 2"),
                "the next press should replace the line, the page says " + line(context));
        RefusalScene.open(context, server, places.processor(), TerminalTypes.COMPANY_STORE, RepairStationScreen.class);
        pressSays(context, "BUY HULL NANOBOTS MK 1", "Hull Nanobots MK 1 packed. You hold 1.");
        context.runOnClient(client -> RefusalScene.screen(client).resize(320, 240));
        DoneScene.awaitDone(context, "Hull Nanobots MK 1 packed. You hold 1.");
        context.runOnClient(client -> RefusalScene.screen(client)
                .resize(
                        client.getWindow().getGuiScaledWidth(),
                        client.getWindow().getGuiScaledHeight()));
    }

    /** At 320 x 240 the parts' names do not fit, so the page says the counts, and still names the pods. */
    private static void theNarrowPageSaysTheShortForm(ClientGameTestContext context, String mole, String prospector) {
        context.runOnClient(client -> RefusalScene.screen(client).resize(320, 240));
        DoneScene.awaitDone(context, "back to " + mole);
        require(
                line(context).contains(" to " + prospector)
                        && line(context).contains("Over cap: 1 on " + prospector)
                        && !line(context).contains("DRILL"),
                "the narrow page should say the short form: " + line(context));
        context.runOnClient(client -> RefusalScene.screen(client)
                .resize(
                        client.getWindow().getGuiScaledWidth(),
                        client.getWindow().getGuiScaledHeight()));
    }

    /** A line asked for on one page is not drawn on a page of the same terminal opened before the answer came. */
    private static void aPageOpenedSinceThePressDoesNotSayIt(ClientGameTestContext context, DoneScene.Places places) {
        DoneScene.open(context, places.console());
        context.runOnClient(client -> {
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            TerminalScreens.press(new TerminalActionPayload(
                    places.console(), Optional.empty(), HangarTerminal.BUY_TUG, new CompoundTag()));
            TerminalViewScreen pressed = (TerminalViewScreen) RefusalScene.screen(client);
            client.gui.setScreen(TerminalScreens.create(pressed.view()));
        });
        awaitTugOnTheActionBar(context);
        require(line(context).isEmpty(), "the page opened since says " + line(context));
    }

    /** A refusal is not lost behind a page opened since the press: that page draws it, as it did before #2534. */
    private static void aPageOpenedSinceThePressStillSaysARefusal(
            ClientGameTestContext context, DoneScene.Places places) {
        DoneScene.open(context, places.console());
        context.runOnClient(client -> {
            TerminalScreens.press(new TerminalActionPayload(
                    places.console(), Optional.empty(), HangarTerminal.TAKE_MOLE, new CompoundTag()));
            TerminalViewScreen pressed = (TerminalViewScreen) RefusalScene.screen(client);
            client.gui.setScreen(TerminalScreens.create(pressed.view()));
        });
        RefusalScene.awaitRefusal(context, "You have a Mole");
    }

    private static void awaitTugOnTheActionBar(ClientGameTestContext context) {
        ClientWait.until(
                context,
                "the tug's line on the action bar",
                client -> actionBar(client).startsWith("Tug "),
                client -> "the action bar says '" + actionBar(client) + "'");
    }

    /**
     * A second press, from a page opened after the first and before its answer: the first answer is still not that
     * page's (#2518). The second is done and says nothing.
     */
    private static void anAnswerIsNotDrawnOnAPageThatPressedSince(
            ClientGameTestContext context, DoneScene.Places places) {
        DoneScene.open(context, places.console());
        context.runOnClient(client -> {
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            TerminalScreens.press(new TerminalActionPayload(
                    places.console(), Optional.empty(), HangarTerminal.BUY_TUG, new CompoundTag()));
            TerminalViewScreen pressed = (TerminalViewScreen) RefusalScene.screen(client);
            client.gui.setScreen(TerminalScreens.create(pressed.view()));
            TerminalScreens.press(new TerminalActionPayload(
                    places.console(), Optional.empty(), HangarTerminal.CANCEL_SCRAP, new CompoundTag()));
        });
        awaitTugOnTheActionBar(context);
        require(line(context).isEmpty(), "the page that pressed since says " + line(context));
    }

    /** Presses {@code button}, and waits for {@code words} on the page, which the action bar does not get too. */
    private static void pressSays(ClientGameTestContext context, String button, String words) {
        context.runOnClient(client -> client.gui.hud.setOverlayMessage(Component.empty(), false));
        RefusalScene.press(context, button);
        DoneScene.awaitDone(context, words);
        require(
                context.computeOnClient(DoneOnScreenClientTest::actionBar).isEmpty(),
                "a line on the page is not said on the action bar too: "
                        + context.computeOnClient(DoneOnScreenClientTest::actionBar));
    }

    private static void crewMoneyKeepsTheLine(ClientGameTestContext context, TestServerContext server, String words) {
        server.runOnServer(world -> require(
                TestMoney.deposit(world, RefusalScene.charter(world), 7).isEmpty(), "a deposit should succeed"));
        // tick-wait: a page that rebuilds late, on its own tick, would wipe it only after the first frame
        context.waitTicks(20);
        DoneScene.awaitDone(context, words);
    }

    private static void aClosedPageLeavesItToTheActionBar(ClientGameTestContext context, DoneScene.Places places) {
        DoneScene.open(context, places.console());
        context.runOnClient(client -> {
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            ClientPlayNetworking.send(new TerminalActionPayload(
                    places.console(), Optional.empty(), HangarTerminal.BUY_TUG, new CompoundTag()));
            client.gui.setScreen(null);
        });
        awaitTugOnTheActionBar(context);
        require(context.computeOnClient(client -> client.gui.screen() == null), "no answer to a press opens a page");
    }

    private static String actionBar(Minecraft client) {
        Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
        return line == null ? "" : line.getString();
    }

    /** The line the open page says. */
    private static String line(ClientGameTestContext context) {
        return context.computeOnClient(client -> ((TerminalViewScreen) RefusalScene.screen(client))
                .line()
                .map(Component::getString)
                .orElse(""));
    }

    private static String serial(TestServerContext server, DoneScene.Places places, boolean prospector) {
        return server.computeOnServer(world -> PodComponents.registration(
                        RefusalScene.pod(world, prospector ? places.prospector() : places.mole()))
                .orElseThrow()
                .serial());
    }
}
