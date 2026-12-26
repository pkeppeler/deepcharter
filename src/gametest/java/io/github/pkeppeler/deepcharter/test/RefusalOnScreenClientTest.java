package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarWriteOffScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;

/**
 * #2431: a press the server refuses is read on the page it was made on, at each terminal, where the action bar is
 * covered. Each refusal has a cause the page did not know of when it was drawn. The pads are in {@code PadClientTest},
 * the write-off in {@code HangarClientTest}.
 */
public class RefusalOnScreenClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            OpenGround.prepare(context, server);
            BlockPos at = server.computeOnServer(RefusalScene::stage);

            theContractTerminalSaysTheNameIsTaken(context, server, at);
            UUID pod = server.computeOnServer(RefusalScene::charterWithAPod);
            thePumpSaysThePackIsFull(context, server, at);
            theTipOfThePressedRowKeepsOffTheRefusal(context, server, at);
            theUpgradeTerminalSaysThePodIsGone(context, server, at, pod);
            theOreProcessorSaysThereIsNothingToSell(context, server, at);
            // From here the crew has spent the account.
            server.runOnServer(world -> require(
                    TestMoney.spend(world, RefusalScene.charter(world), account(world))
                            .isEmpty(),
                    "spending should succeed"));
            ClientWait.until(
                    context,
                    "the empty account",
                    client -> ClientCharter.view()
                            .filter(found -> found.balance() == 0)
                            .isPresent());
            pressIsRefused(
                    context,
                    server,
                    at,
                    TerminalTypes.REPAIR_STATION,
                    RepairStationScreen.class,
                    "REPAIR 10 HP",
                    "The account does not hold that much");
            pressIsRefused(
                    context,
                    server,
                    at,
                    TerminalTypes.COMPANY_STORE,
                    RepairStationScreen.class,
                    "BUY ",
                    "The account does not hold that much");
            pressIsRefused(
                    context,
                    server,
                    at,
                    HangarTerminal.TYPE,
                    HangarScreen.class,
                    "MOVE",
                    "Need 2 empty pods at the bay");
            aQuestionTheServerClosesIsRefusedOnce(context, server, at, pod);
            context.setScreen(() -> null);
        }
    }

    /**
     * A question takes its first press back as it is left. When the console is gone at the second press, the server has
     * closed the page and said why, and the press taken back would be refused, and heard, a second time.
     */
    private static void aQuestionTheServerClosesIsRefusedOnce(
            ClientGameTestContext context, TestServerContext server, BlockPos at, UUID lost) {
        server.runOnServer(world -> RefusalScene.pod(world, lost)
                .damageHull(RefusalScene.pod(world, lost).maxHull()));
        RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);
        RefusalScene.press(context, "WRITE OFF");
        ClientWait.screen(context, HangarWriteOffScreen.class);
        RefusalScene.press(context, "WRITE OFF: $");
        // tick-wait: the server ignores a second press this soon after the first, as a double click
        context.waitTicks(HangarView.CONFIRM_DELAY_TICKS + 10);
        List<TerminalRefusal> refusals = Collections.synchronizedList(new ArrayList<>());
        TerminalEvents.REFUSED.register((player, refusal) -> refusals.add(refusal));
        server.runOnServer(world -> world.overworld().setBlock(at, Blocks.AIR.defaultBlockState(), 3));
        RefusalScene.press(context, "CONFIRM: $");
        ClientWait.until(context, "the question closed", client -> client.gui.screen() == null);
        // tick-wait: a press taken back would have been refused by now
        context.waitTicks(20);
        require(
                List.copyOf(refusals).equals(List.of(TerminalRefusal.NO_SUCH_TERMINAL)),
                "the press should be refused once, got " + refusals);
    }

    private static void theContractTerminalSaysTheNameIsTaken(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        RefusalScene.open(context, server, at, ContractTerminal.TYPE, ContractScreen.class);
        // Someone else founds under the name the moment before.
        server.runOnServer(world ->
                require(Charters.found(world, UUID.randomUUID(), "Taken Name").isEmpty(), "founding should succeed"));
        ClientWait.until(
                context,
                "the name field",
                client -> client.gui.screen() instanceof ContractScreen screen
                        && screen.children().stream().anyMatch(EditBox.class::isInstance));
        context.runOnClient(client -> RefusalScene.screen(client).children().stream()
                .filter(EditBox.class::isInstance)
                .map(EditBox.class::cast)
                .forEach(field -> field.setValue("Taken Name")));
        RefusalScene.press(context, "FOUND CHARTER");
        RefusalScene.awaitRefusal(context, "Another charter has that name");
    }

    private static void thePumpSaysThePackIsFull(ClientGameTestContext context, TestServerContext server, BlockPos at) {
        RefusalScene.open(context, server, at, TerminalTypes.FUEL_PUMP, FuelPumpScreen.class);
        server.runOnServer(RefusalScene::fillPack);
        RefusalScene.press(context, "TANK $");
        RefusalScene.awaitRefusal(context, "Your inventory is full");
        // The greeting's price stays, and a crew mate's money moving the account does not wipe the line.
        server.runOnServer(world -> require(
                TestMoney.deposit(world, RefusalScene.charter(world), 7).isEmpty(), "a deposit should succeed"));
        ClientWait.until(
                context,
                "the new balance beside the refusal and the price",
                client -> RefusalScene.refusals(client).contains("Your inventory is full")
                        && RefusalScene.drawn(client).stream().anyMatch(line -> line.endsWith("007"))
                        && RefusalScene.drawn(client).stream().anyMatch(line -> line.endsWith("A LITRE.")),
                RefusalScene::said);
        // tick-wait: a page that rebuilds late, on its own tick, would wipe it only after the first frame
        context.waitTicks(20);
        RefusalScene.awaitRefusal(context, "Your inventory is full");
        // The next press that works clears it.
        server.runOnServer(world -> RefusalScene.player(world).getInventory().clearContent());
        RefusalScene.press(context, "TANK $");
        awaitNoRefusal(context, "Your inventory is full");
    }

    /**
     * In the narrowest GUI a row's tip takes the greeting's place. The pointer still rests on the row just pressed, and
     * its tip must not hide why the press was refused; another row's tip shows again.
     */
    private static void theTipOfThePressedRowKeepsOffTheRefusal(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        context.getInput().resizeWindow(640, 480);
        try {
            RefusalScene.open(context, server, at, TerminalTypes.FUEL_PUMP, FuelPumpScreen.class);
            server.runOnServer(RefusalScene::fillPack);
            pointAt(context, "TANK $");
            ClientWait.until(
                    context,
                    "the tip over the greeting's place",
                    client -> !strangersInTheRoom(client).isEmpty(),
                    client -> "no tip there");
            RefusalScene.press(context, "TANK $");
            RefusalScene.awaitRefusal(context, "Your inventory is full");
            require(
                    context.computeOnClient(client -> strangersInTheRoom(client))
                            .isEmpty(),
                    "the pressed row's tip covers the refusal: "
                            + context.computeOnClient(client -> strangersInTheRoom(client)));
            pointAt(context, "CAN $");
            ClientWait.until(
                    context,
                    "another row's tip",
                    client -> !strangersInTheRoom(client).isEmpty(),
                    client -> "no tip");
            server.runOnServer(
                    world -> RefusalScene.player(world).getInventory().clearContent());
            context.setScreen(() -> null);
        } finally {
            context.getInput().resizeWindow(854, 480);
        }
    }

    private static void pointAt(ClientGameTestContext context, String label) {
        double[] middle = context.computeOnClient(client -> {
            Button button = RefusalScene.button(client, label).orElseThrow();
            return new double[] {button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0};
        });
        ClientCursor.moveTo(context, middle[0], middle[1]);
    }

    /** The lines in the refusal's room that are neither the greeting nor a refusal: a tip's. */
    private static List<String> strangersInTheRoom(Minecraft client) {
        TerminalViewScreen page = (TerminalViewScreen) RefusalScene.screen(client);
        AboutTip.Rect room = page.refusalRoom();
        int refusal = CrtTuning.current().refusalColor();
        return DrawnText.atCursor(page).stream()
                .filter(line -> line.color() != refusal
                        && !page.typewriter().text().contains(line.text())
                        && ClientChecks.overlaps(
                                line.box(), new ClientChecks.Box(room.x(), room.y(), room.width(), room.height())))
                .map(DrawnText.Drawn::text)
                .toList();
    }

    private static void theUpgradeTerminalSaysThePodIsGone(
            ClientGameTestContext context, TestServerContext server, BlockPos at, UUID pod) {
        RefusalScene.open(context, server, at, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);
        // A crew mate flies the pod off while the page still shows it.
        server.runOnServer(world -> RefusalScene.pod(world, pod)
                .setPos(RefusalScene.pod(world, pod).position().add(0, 0, 30)));
        RefusalScene.press(context, "BUY TIER 1");
        // #2518: the page named that pod, so the press says so and buys for no other.
        RefusalScene.awaitRefusal(context, "The pod here changed: nothing was done");
        context.takeScreenshot("upgrade-pod-changed");
        server.runOnServer(world -> RefusalScene.pod(world, pod)
                .setPos(RefusalScene.pod(world, pod).position().add(0, 0, -30)));
    }

    private static void theOreProcessorSaysThereIsNothingToSell(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        RefusalScene.open(context, server, at, TerminalTypes.ORE_PROCESSOR, OreProcessorScreen.class);
        RefusalScene.press(context, "SELL ALL CARRIED CARGO");
        RefusalScene.awaitRefusal(context, "There is no ore or find to sell");
        RefusalScene.press(context, "WITHDRAW ORE");
        awaitNoRefusal(context, "There is no ore or find to sell");
    }

    private static void pressIsRefused(
            ClientGameTestContext context,
            TestServerContext server,
            BlockPos at,
            TerminalType type,
            Class<? extends Screen> page,
            String button,
            String line) {
        RefusalScene.open(context, server, at, type, page);
        RefusalScene.press(context, button);
        RefusalScene.awaitRefusal(context, line);
    }

    private static void awaitNoRefusal(ClientGameTestContext context, String words) {
        ClientWait.until(
                context,
                "the page no longer saying '" + words + "'",
                client -> client.gui.screen() != null
                        && !RefusalScene.refusals(client).contains(words),
                RefusalScene::said);
    }

    private static long account(MinecraftServer server) {
        return Charters.findOrThrow(server, RefusalScene.charter(server))
                .orElseThrow()
                .account();
    }
}
