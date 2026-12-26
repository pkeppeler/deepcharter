package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueKeys;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout.Rect;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueState;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarPaintScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.TowJob;
import io.github.pkeppeler.deepcharter.hangar.TowJobData;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pad.PadView;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalParts;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import io.github.pkeppeler.deepcharter.test.support.RepairRows;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Util;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * #2553: a double click on a button whose second press would mean something else than its first presses it once,
 * whether both clicks come before the server's answer or the second comes after it, and the page shows no refusal for
 * it. Two separate clicks, and two clicks on goods sold by the piece, are two presses.
 *
 * <p>A double click is given to the screen with the flag vanilla sets on a click inside its 250 ms, which a test that
 * waits for ticks cannot keep to with the real mouse: a tick, and so the answer, may come between two of its clicks.
 *
 * <p>#2596: a double click on a button that opens a page or turns a sheet presses nothing on what it opens.
 *
 * <p>#2613: the same for a click that leaves the spec sheet, on its CLOSE switch, off its card or on its Recipes link.
 */
public class TerminalDoubleClickClientTest implements FabricClientGameTest {
    /** Long enough for every press sent to have been answered. */
    private static final int ANSWERED_TICKS = 20;

    private static final List<OreType> TWO_ORES = List.of(OreType.IRONIUM, OreType.BRONZIUM);

    private record Spot(double x, double y) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            OpenGround.prepare(context, server);
            BlockPos at = server.computeOnServer(RefusalScene::stage);
            UUID mole = server.computeOnServer(RefusalScene::charterWithAPod);
            UUID pod = prospectorInPlaceOf(server, mole);

            aDoubleClickOnATierBuysOne(context, server, at, pod);
            aDoubleClickAsksAboutAPartOfNoUseYetAndBuysNone(context, server, at);
            UUID tanker = server.computeOnServer(
                    world -> parked(world, PodRegistry.POD).getUUID());
            goodsSoldByThePieceAreSoldAtEachClick(context, server, at, tanker);
            server.runOnServer(world -> RefusalScene.pod(world, tanker).discard());
            aDoubleClickOnRestoreRestoresOne(context, server, at);
            aDoubleClickOnBuyTugBuysOne(context, server, at);
            aDoubleClickOnTakeAllTakesOneOre(context, server, at);
            aDoubleClickOnDeliverHandsInOneRound(context, server, at);
            aDoubleClickOnTheFreeTugBuysNoSecond(context, server, at);
            aDoubleClickBuysOneKeptToolAndTwoOfWhatIsUsedUp(context, server, at);
            aDoubleClickOnThePaintShopsBackStopsAtTheConsole(context, server, at);
            aDoubleClickOnTheCrewListsBackLeavesItShut(context, server, at);
            aDoubleClickOnWithdrawOreTakesNoneAtTheNarrowestGui(context, server, at);
            aDoubleClickOnAPagerTurnsTwoPages(context);
            aDoubleClickIntoAndOutOfTheRecipeConsolePressesOnce(context, server, at);
            aDoubleClickThatClosesTheSpecSheetBuysNothing(context, server, at);
            aDoubleClickOnTheSheetsRecipesLinkStaysOnTheConsole(context, singleplayer);
            context.setScreen(() -> null);
        }
    }

    private static void aDoubleClickOnATierBuysOne(
            ClientGameTestContext context, TestServerContext server, BlockPos at, UUID pod) {
        RefusalScene.open(context, server, at, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);

        // Both clicks before the answer. The page opens on the scanner, whose rows start at tier 1.
        doubleClickInOneFrame(context, spot(context, "BUY TIER 1"));
        expectTier(context, server, pod, 1, "a double click before the answer");

        // The second click after the answer, which has put the next tier's row under the pointer.
        Spot next = spot(context, "BUY TIER 2");
        click(context, next, false);
        ClientWait.until(
                context,
                "the next tier's row",
                client -> RefusalScene.button(client, "BUY TIER 3").isPresent(),
                RefusalScene::said);
        click(context, next, true);
        expectTier(context, server, pod, 2, "a double click across the answer");

        // A page built again while the press is unanswered builds its button inactive.
        Spot third = spot(context, "BUY TIER 3");
        context.runOnClient(client -> {
            require(press(third, false), "the click should be taken");
            Screen screen = RefusalScene.screen(client);
            screen.resize(screen.width, screen.height);
            require(!press(third, false), "the rebuilt button should be inactive until the answer");
        });
        expectTier(context, server, pod, 3, "a press on a page built again");

        // A second click while the first is unanswered, however long after it, finds the button inactive.
        UUID bare = prospectorInPlaceOf(server, pod);
        RefusalScene.open(context, server, at, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);
        Spot first = spot(context, "BUY TIER 1");
        context.runOnClient(client -> {
            require(press(first, false), "the first click should be taken");
            require(!press(first, false), "the button should be inactive until the answer");
        });
        expectTier(context, server, bare, 1, "a slow double click before the answer");

        // Two separate clicks, each after the answer, buy two tiers.
        click(context, spot(context, "BUY TIER 2"), false);
        ClientWait.until(
                context,
                "the next tier's row",
                client -> RefusalScene.button(client, "BUY TIER 3").isPresent(),
                RefusalScene::said);
        click(context, spot(context, "BUY TIER 3"), false);
        expectTier(context, server, bare, 3, "two separate clicks");
        server.runOnServer(world -> RefusalScene.pod(world, bare).discard());
    }

    /** A pilot alone is asked twice for the crew map (#2290): the asking press is the double click's only one. */
    private static void aDoubleClickAsksAboutAPartOfNoUseYetAndBuysNone(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        UUID pod = server.computeOnServer(world -> {
            PodEntity made = parked(world, PodRegistry.PROSPECTOR);
            for (ComponentTrack track :
                    List.of(ComponentTrack.MAP_MEMORY, ComponentTrack.MAP_ABOVE, ComponentTrack.MAP_OUTLINES)) {
                PodComponents.install(made, ComponentItems.mint(world, track, 1, RefusalScene.charter(world)));
            }
            return made.getUUID();
        });
        RefusalScene.open(context, server, at, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);
        context.runOnClient(
                client -> UpgradeShown.reveal((UpgradeScreen) RefusalScene.screen(client), ComponentTrack.MAP_CREW));
        context.clickScreenButton("CREW MAP  T0");
        long funds = server.computeOnServer(TerminalDoubleClickClientTest::account);
        doubleClickInOneFrame(context, spot(context, "BUY TIER 1"));
        context.waitTicks(ANSWERED_TICKS);
        require(
                server.computeOnServer(TerminalDoubleClickClientTest::account) == funds,
                "a double click on a part of no use yet should only ask about it");
        require(
                context.computeOnClient(client ->
                        RefusalScene.button(client, "NO CREWMATES YET").isPresent()),
                "the page should ask");
        server.runOnServer(world -> RefusalScene.pod(world, pod).discard());
    }

    private static void aDoubleClickOnBuyTugBuysOne(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);
        long funds = server.computeOnServer(TerminalDoubleClickClientTest::account);
        Spot buy = spot(context, "TUG: ");
        doubleClickAcrossTheAnswer(context, buy);
        long paid = funds - server.computeOnServer(TerminalDoubleClickClientTest::account);
        require(paid == HangarPrices.tug(), "a double click should buy one tug, it cost $" + paid);
    }

    /** The row taken whole goes, and the next ore's moves under the pointer. */
    private static void aDoubleClickOnTakeAllTakesOneOre(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        UUID pod = parkedWithTwoOres(server);
        RefusalScene.open(context, server, at, TerminalTypes.ORE_PROCESSOR, OreProcessorScreen.class);
        RefusalScene.press(context, "WITHDRAW ORE");
        Spot all = spot(context, "TAKE ALL");
        doubleClickAcrossTheAnswer(context, all);
        int left = oreLeft(server, pod);
        require(left == 1, "a double click on TAKE ALL should take one ore, " + left + " left in the hold");
        // BACK leaves CLOSE under the pointer: the second click of a double click must not close the page.
        Spot back = spot(context, "BACK");
        context.runOnClient(client -> {
            require(press(back, false), "BACK should be taken");
            press(back, true);
        });
        require(
                context.computeOnClient(client -> client.gui.screen() instanceof OreProcessorScreen),
                "a double click on BACK closed the page");
        server.runOnServer(world -> RefusalScene.pod(world, pod).discard());
    }

    /** A new parked pod with one each of {@link #TWO_ORES} in its hold, and the player's pack emptied. */
    private static UUID parkedWithTwoOres(TestServerContext server) {
        return server.computeOnServer(world -> {
            PodEntity made = parked(world, PodRegistry.POD);
            TWO_ORES.forEach(ore -> made.cargo().tryAdd(made, HoldReason.MINED, OreRegistry.stack(ore)));
            RefusalScene.player(world).getInventory().clearContent();
            return made.getUUID();
        });
    }

    private static int oreLeft(TestServerContext server, UUID pod) {
        return server.computeOnServer(world -> TWO_ORES.stream()
                .mapToInt(ore -> RefusalScene.pod(world, pod).cargo().count(ore))
                .sum());
    }

    /** A second round of a repeatable order would be handed in by the second click. */
    private static void aDoubleClickOnDeliverHandsInOneRound(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        WorkOrder order = WorkOrder.MORALE_INITIATIVE;
        server.runOnServer(world -> {
            Charters.recordDeepestPoint(
                    world, RefusalScene.charter(world), LayerChain.topDepth(world.registryAccess(), 2));
            Inventory inventory = RefusalScene.player(world).getInventory();
            inventory.clearContent();
            for (int i = 0; i < 2 * order.quantity(); i++) {
                inventory.add(OreRegistry.stack(order.ore()));
            }
        });
        RefusalScene.open(context, server, at, TerminalTypes.ORE_PROCESSOR, OreProcessorScreen.class);
        RefusalScene.press(context, "WORK ORDERS");
        Spot row = spot(context, "DELIVER SILVERIUM");
        doubleClickAcrossTheAnswer(context, row);
        int left = server.computeOnServer(
                world -> RefusalScene.player(world).getInventory().countItem(OreRegistry.item(order.ore())));
        require(left == order.quantity(), "a double click on DELIVER should hand in one round, " + left + " ore left");
    }

    /** The free tug of the first tow is offered once: a second press buys the next one on the account. */
    private static void aDoubleClickOnTheFreeTugBuysNoSecond(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        server.runOnServer(world -> world.getDataStorage()
                .computeIfAbsent(TowJobData.TYPE)
                .put(new TowJobData.Job(
                        RefusalScene.charter(world),
                        Optional.empty(),
                        false,
                        false,
                        Optional.of(0),
                        false,
                        Optional.empty(),
                        true,
                        Optional.of(RefusalScene.player(world).getUUID()))));
        RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);
        long funds = server.computeOnServer(TerminalDoubleClickClientTest::account);
        Spot free = spot(context, "TUG: FREE");
        doubleClickAcrossTheAnswer(context, free);
        long paid = funds - server.computeOnServer(TerminalDoubleClickClientTest::account);
        require(paid == 0, "a double click on the free tug should buy nothing more, it cost $" + paid);
        require(
                !server.computeOnServer(world -> TowJob.owesTug(world, RefusalScene.charter(world))),
                "the first press should have taken the free tug");
    }

    /** A tether is kept, so the second click buys none; flares are used up, so each click buys one. */
    private static void aDoubleClickBuysOneKeptToolAndTwoOfWhatIsUsedUp(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        server.runOnServer(world -> RefusalScene.player(world).getInventory().clearContent());
        RefusalScene.open(context, server, at, TerminalTypes.REPAIR_STATION, RepairStationScreen.class);
        context.clickScreenButton(RepairRows.label(RepairStationScreen.Tab.SUPPLIES));
        for (Consumable item : List.of(Consumable.THROWN_FLARE, Consumable.TETHER)) {
            Spot row = rowSpot(
                    context,
                    "BUY "
                            + new ItemStack(RepairRegistry.item(item))
                                    .getHoverName()
                                    .getString()
                                    .toUpperCase(Locale.ROOT));
            doubleClickInOneFrame(context, row);
            context.waitTicks(ANSWERED_TICKS);
            int held = server.computeOnServer(
                    world -> RefusalScene.player(world).getInventory().countItem(RepairRegistry.item(item)));
            int want = item.kind() == Consumable.Kind.TOOL ? 1 : 2;
            require(held == want, "a double click on " + item + " should leave " + want + ", the pack holds " + held);
        }
    }

    /** The row whose label starts with {@code name}, scrolled to if the list does not show it. */
    private static Spot rowSpot(ClientGameTestContext context, String name) {
        for (int first = 0;
                context.computeOnClient(client -> RefusalScene.button(client, name))
                        .isEmpty();
                first++) {
            require(first < 40, "no row " + name);
            int from = first;
            context.runOnClient(
                    client -> ScreenScroll.scrollTo((RepairStationScreen) RefusalScene.screen(client), from));
            context.waitTicks(1);
        }
        return spot(context, name);
    }

    /**
     * The console's CLOSE is under the paint shop's BACK. A single click still closes a page just opened, and one on
     * another spot works at once after a page turns.
     */
    private static void aDoubleClickOnThePaintShopsBackStopsAtTheConsole(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);
        realClick(context, spot(context, "CLOSE"));
        require(
                context.computeOnClient(client -> client.gui.screen() == null),
                "a click on CLOSE as the console opened should close it");

        RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);
        Spot paint = spot(context, "PAINT POD");
        realClick(context, paint);
        Spot back = spot(context, "BACK");
        realDoubleClick(context, back);
        require(
                context.computeOnClient(client -> client.gui.screen() instanceof HangarScreen),
                "a double click on the paint shop's BACK should leave the console open");

        realClick(context, paint);
        ClientWait.screen(context, HangarPaintScreen.class);
        realClick(context, back);
        realClick(context, paint);
        require(
                context.computeOnClient(client -> client.gui.screen() instanceof HangarPaintScreen),
                "a click on another spot should work as soon as the page has turned");

        realClick(context, back);
        waitPastADoubleClick(context);
        realClick(context, spot(context, "CLOSE"));
        require(
                context.computeOnClient(client -> client.gui.screen() == null),
                "a later click on CLOSE, where BACK was, should close the console");
    }

    /** The crew list's BACK stands where the button that opened it does. */
    private static void aDoubleClickOnTheCrewListsBackLeavesItShut(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        server.runOnServer(world -> {
            UUID mate = UUID.randomUUID();
            require(
                    Charters.apply(world, mate, RefusalScene.charter(world)).isEmpty(),
                    "applying to the charter should succeed");
            // An open charter signs an applicant on at once, and then has none to approve.
            Charters.approve(world, RefusalScene.player(world).getUUID(), mate);
        });
        RefusalScene.open(context, server, at, ContractTerminal.TYPE, ContractScreen.class);
        realClick(context, spot(context, "CREW LIST"));
        // BACK is where CREW LIST was: sooner than this, the two clicks are one double click.
        waitPastADoubleClick(context);
        realDoubleClick(context, spot(context, "BACK"));
        require(
                context.computeOnClient(
                        client -> RefusalScene.button(client, "CREW LIST").isPresent()),
                "a double click on the crew list's BACK should not open it again");
    }

    /** At 320 x 240 the second ore's ONE lies under the right end of WITHDRAW ORE. */
    private static void aDoubleClickOnWithdrawOreTakesNoneAtTheNarrowestGui(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        UUID pod = parkedWithTwoOres(server);
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(1);
        RefusalScene.open(context, server, at, TerminalTypes.ORE_PROCESSOR, OreProcessorScreen.class);
        require(
                context.computeOnClient(client -> RefusalScene.screen(client).width) == 320,
                "the case is for the narrowest GUI");
        Spot withdraw = spot(context, "WITHDRAW ORE");
        ScreenRectangle pressed = context.computeOnClient(client ->
                RefusalScene.button(client, "WITHDRAW ORE").orElseThrow().getRectangle());
        realClick(context, withdraw);
        ScreenRectangle under =
                context.computeOnClient(client -> ClientChecks.buttons(RefusalScene.screen(client)).stream()
                        .map(Button::getRectangle)
                        .filter(button -> button.overlaps(pressed))
                        .findFirst()
                        .orElseThrow(
                                () -> new AssertionError("no button of the withdraw list lies under WITHDRAW ORE")));
        realClick(context, spot(context, "BACK"));
        waitPastADoubleClick(context);
        ScreenRectangle both = Objects.requireNonNull(pressed.intersection(under), "they overlap");
        realDoubleClick(context, new Spot(both.left() + both.width() / 2.0, both.top() + both.height() / 2.0));
        int left = oreLeft(server, pod);
        require(
                context.computeOnClient(client -> ((OreProcessorScreen) RefusalScene.screen(client)).withdrawing()),
                "a double click on WITHDRAW ORE should open the list");
        require(left == 2, "a double click on WITHDRAW ORE should take no ore, " + left + " left in the hold");
        server.runOnServer(world -> RefusalScene.pod(world, pod).discard());
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(1);
    }

    /** A pager stays where it was, so a second click on it is not held. */
    private static void aDoubleClickOnAPagerTurnsTwoPages(ClientGameTestContext context) {
        List<PadView.Destination> many = IntStream.range(0, 60)
                .mapToObj(i -> new PadView.Destination(false, 2, new UUID(0, i), "", 100 + i, false))
                .toList();
        TerminalView view = new TerminalView(
                BlockPos.ZERO,
                PadRegistry.HOIST_HOUSE.id(),
                Optional.of(new PadView(true, false, many, Optional.empty(), "", 0, Optional.empty())),
                List.of(),
                PodChoice.NONE);
        context.setScreen(() -> TerminalScreens.create(view));
        realDoubleClick(context, spot(context, "MORE 1/"));
        require(
                context.computeOnClient(
                        client -> RefusalScene.button(client, "MORE 3/").isPresent()),
                "a double click on MORE should turn two pages: " + context.computeOnClient(RefusalScene::drawn));
        context.setScreen(() -> null);
    }

    /**
     * The upgrade terminal's unlock line opens the recipe console, which a click off its casing leaves: the unlock line
     * is off it, and so is the right end of BUY.
     */
    private static void aDoubleClickIntoAndOutOfTheRecipeConsolePressesOnce(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        UUID pod = server.computeOnServer(
                world -> parked(world, PodRegistry.PROSPECTOR).getUUID());
        RefusalScene.open(context, server, at, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);
        Spot buy = rightEnd(context, "BUY TIER 1");
        context.runOnClient(
                client -> UpgradeShown.reveal((UpgradeScreen) RefusalScene.screen(client), ComponentTrack.STRONGBOX));
        context.clickScreenButton("STRONGBOX  T0");
        Spot unlock = rightEnd(context, "FROM A LAYER");
        realDoubleClick(context, unlock);
        require(
                context.computeOnClient(client -> client.gui.screen() instanceof RecipeConsoleScreen),
                "a double click on the unlock line should open the console and leave it open");

        RefusalScene.open(context, server, at, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);
        long funds = server.computeOnServer(TerminalDoubleClickClientTest::account);
        context.runOnClient(client -> client.gui.setScreen(new RecipeConsoleScreen(
                RefusalScene.screen(client), PartUnits.unit(ComponentTrack.DRILL), CatalogueState.Mode.RECIPES)));
        realDoubleClick(context, buy);
        require(
                context.computeOnClient(client -> client.gui.screen() instanceof UpgradeScreen),
                "a click off the console's casing should leave it");
        require(
                server.computeOnServer(TerminalDoubleClickClientTest::account) == funds,
                "a double click that leaves the console should buy nothing");
        server.runOnServer(world -> RefusalScene.pod(world, pod).discard());
    }

    /**
     * The sheet opened with its key over the fuel pump: CLOSE lies over a ware, and so does the space off the card. A
     * single click leaves the sheet, a later one on the same spot buys, and the second click of a double click does
     * neither that nor close a sheet that was waiting.
     */
    private static void aDoubleClickThatClosesTheSpecSheetBuysNothing(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        UUID pod = server.computeOnServer(world -> {
            PodEntity made = parked(world, PodRegistry.POD);
            made.setFuel(0f);
            return made.getUUID();
        });
        RefusalScene.open(context, server, at, TerminalTypes.FUEL_PUMP, FuelPumpScreen.class);
        Spot can = spot(context, "CAN ");

        Spot close = closeOverAButton(context, can);
        // Off the card: the right end of the last button of the row is past the sheet's console at this size.
        Spot off = rightEnd(context, "TANK ");

        for (Spot spot : List.of(close, off)) {
            String where = spot == close ? "on CLOSE" : "off the card";
            waitPastADoubleClick(context);
            openSheet(context, can);
            Bought before = bought(server, pod);
            realDoubleClick(context, spot);
            require(
                    context.computeOnClient(client -> client.gui.screen() instanceof FuelPumpScreen),
                    "a click " + where + " should leave the sheet for the pump");
            require(
                    bought(server, pod).equals(before),
                    "a double click " + where + " should buy nothing: " + before + " became " + bought(server, pod));

            openSheet(context, can);
            realClick(context, spot);
            require(
                    context.computeOnClient(client -> client.gui.screen() instanceof FuelPumpScreen),
                    "one click " + where + " should leave the sheet at once");
            waitPastADoubleClick(context);
            realClick(context, spot);
            context.waitTicks(ANSWERED_TICKS);
            require(!bought(server, pod).equals(before), "a later click " + where + " should buy, as before");
        }

        // A sheet that was waiting opens as this one closes.
        waitPastADoubleClick(context);
        context.setScreen(() -> new SpecSheetScreen(ComponentItems.item(ComponentTrack.DRILL)));
        Spot switchSpot = context.computeOnClient(client -> {
            Rect rect = Objects.requireNonNull(sheet(client).closeSwitch(), "the sheet is open");
            return new Spot(rect.x() + rect.width() / 2.0, rect.y() + rect.height() / 2.0);
        });
        ClientCursor.moveTo(context, switchSpot.x(), switchSpot.y());
        context.runOnClient(client -> {
            long window = client.getWindow().handle();
            MouseButtonInfo left = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0);
            double x = client.mouseHandler.xpos();
            double y = client.mouseHandler.ypos();
            client.mouseHandler.onButton(window, left, InputConstants.PRESS);
            client.mouseHandler.onButton(window, left, InputConstants.RELEASE);
            client.gui.setScreen(new SpecSheetScreen(ComponentItems.item(ComponentTrack.DRILL)));
            client.mouseHandler.onMove(window, x, y, 0, 0);
            client.mouseHandler.onButton(window, left, InputConstants.PRESS);
            client.mouseHandler.onButton(window, left, InputConstants.RELEASE);
        });
        require(
                context.computeOnClient(client -> client.gui.screen() instanceof SpecSheetScreen),
                "a double click on CLOSE should leave the next sheet open");
        context.setScreen(() -> null);
        server.runOnServer(world -> RefusalScene.pod(world, pod).discard());
    }

    /** What the pump sells, as the server has it. */
    private record Bought(long account, float litres, int cans) {}

    private static Bought bought(TestServerContext server, UUID pod) {
        return server.computeOnServer(world -> new Bought(
                account(world),
                FuelPump.litres(RefusalScene.pod(world, pod)),
                RefusalScene.player(world)
                        .getInventory()
                        .countItem(RepairRegistry.item(Consumable.RESERVE_FUEL_TANK))));
    }

    /** The console the link opens is narrower than the sheet: the link's left end is off it, which leaves it. */
    private static void aDoubleClickOnTheSheetsRecipesLinkStaysOnTheConsole(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.setScreen(() -> null);
        ItemStack held = new ItemStack(TerminalParts.PUMP_MOTOR);
        ContainerScreen chest = CatalogueScene.openChest(context, singleplayer, List.of(held));
        Rect slot = CatalogueScene.slotCell(
                context, chest, s -> s.hasItem() && s.getItem().is(held.getItem()));
        Spot motor = new Spot(slot.x() + slot.width() / 2.0, slot.y() + slot.height() / 2.0);

        openSheet(context, motor);
        Spot link = context.computeOnClient(client -> {
            Rect rect = Objects.requireNonNull(sheet(client).recipesLink(), "the sheet is open");
            return new Spot(rect.x() + 2, rect.y() + rect.height() / 2.0);
        });
        realDoubleClick(context, link);
        require(
                context.computeOnClient(client -> client.gui.screen() instanceof RecipeConsoleScreen),
                "a double click on the Recipes link should open the console and leave it open");

        waitPastADoubleClick(context);
        realClick(context, link);
        require(
                context.computeOnClient(client -> client.gui.screen() == chest),
                "a later click off the console should leave it, as before");
        context.setScreen(() -> null);
    }

    /** Presses the spec sheet key with the cursor on {@code item}. */
    private static void openSheet(ClientGameTestContext context, Spot item) {
        ClientCursor.moveTo(context, item.x(), item.y());
        context.getInput().pressKey(CatalogueKeys.SPEC_SHEET);
        ClientWait.screen(context, SpecSheetScreen.class);
    }

    private static void closeSheet(ClientGameTestContext context) {
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        context.waitTicks(1);
    }

    private static SpecSheetScreen sheet(Minecraft client) {
        return (SpecSheetScreen) RefusalScene.screen(client);
    }

    /** A spot of the sheet's CLOSE switch over a live button of the page under it. The sheet is left closed. */
    private static Spot closeOverAButton(ClientGameTestContext context, Spot item) {
        List<ScreenRectangle> live =
                context.computeOnClient(client -> ClientChecks.buttons(RefusalScene.screen(client)).stream()
                        .filter(button -> button.active)
                        .map(Button::getRectangle)
                        .toList());
        openSheet(context, item);
        ScreenRectangle close = context.computeOnClient(client -> {
            Rect rect = Objects.requireNonNull(sheet(client).closeSwitch(), "the sheet is open");
            return new ScreenRectangle(rect.x(), rect.y(), rect.width(), rect.height());
        });
        closeSheet(context);
        ScreenRectangle both = live.stream()
                .flatMap(button -> Optional.ofNullable(button.intersection(close)).stream())
                .findFirst()
                .orElseThrow(() -> new AssertionError("no live button of the pump lies under CLOSE " + close));
        return new Spot(both.left() + both.width() / 2.0, both.top() + both.height() / 2.0);
    }

    private static Spot rightEnd(ClientGameTestContext context, String label) {
        spot(context, label);
        return context.computeOnClient(client -> {
            Button button = RefusalScene.button(client, label).orElseThrow();
            return new Spot(button.getRight() - 2, button.getY() + button.getHeight() / 2.0);
        });
    }

    /** One click of the real mouse, and whatever it opens laid out. */
    private static void realClick(ClientGameTestContext context, Spot at) {
        ClientCursor.moveTo(context, at.x(), at.y());
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
    }

    /**
     * Two clicks of the real mouse in one client task, which vanilla times as a double click. A screen change reads the
     * system's pointer again, which in a test is not where the cursor was put, so it is put back before the second.
     */
    private static void realDoubleClick(ClientGameTestContext context, Spot at) {
        ClientCursor.moveTo(context, at.x(), at.y());
        context.runOnClient(client -> {
            long window = client.getWindow().handle();
            double x = client.mouseHandler.xpos();
            double y = client.mouseHandler.ypos();
            MouseButtonInfo left = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0);
            for (int click = 0; click < 2; click++) {
                client.mouseHandler.onMove(window, x, y, 0, 0);
                client.mouseHandler.onButton(window, left, InputConstants.PRESS);
                client.mouseHandler.onButton(window, left, InputConstants.RELEASE);
            }
        });
        context.waitTicks(ANSWERED_TICKS);
    }

    /** Waits until a click can no longer be the second of a double click with the one before it. */
    private static void waitPastADoubleClick(ClientGameTestContext context) {
        long from = context.computeOnClient(client -> Util.getMillis());
        ClientWait.until(
                context,
                "the time of a double click to pass",
                client -> Util.getMillis() - from > MouseHandler.DOUBLE_CLICK_THRESHOLD_MS,
                client -> "waiting");
    }

    private static long account(MinecraftServer server) {
        return Charters.findOrThrow(server, RefusalScene.charter(server))
                .orElseThrow()
                .account();
    }

    /** A new pod of the charter, parked beside the player. */
    private static PodEntity parked(MinecraftServer server, EntityType<PodEntity> type) {
        PodEntity pod = TestEntities.create(type, server.overworld());
        pod.setPos(RefusalScene.player(server).position().add(0, 0, 4));
        server.overworld().addFreshEntity(pod);
        PodComponents.register(pod, RefusalScene.charter(server));
        return pod;
    }

    /** A bare pod that takes tier 3, registered to the charter, where {@code old} stood. */
    private static UUID prospectorInPlaceOf(TestServerContext server, UUID old) {
        return server.computeOnServer(world -> {
            PodEntity gone = RefusalScene.pod(world, old);
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, world.overworld());
            pod.setPos(gone.position());
            gone.discard();
            world.overworld().addFreshEntity(pod);
            PodComponents.register(pod, RefusalScene.charter(world));
            return pod.getUUID();
        });
    }

    private static void goodsSoldByThePieceAreSoldAtEachClick(
            ClientGameTestContext context, TestServerContext server, BlockPos at, UUID pod) {
        server.runOnServer(world -> RefusalScene.pod(world, pod).setFuel(0f));
        RefusalScene.open(context, server, at, TerminalTypes.FUEL_PUMP, FuelPumpScreen.class);
        twoClicks(context, spot(context, "BUY 1 L"));
        context.waitTicks(ANSWERED_TICKS);
        float litres = server.computeOnServer(world -> FuelPump.litres(RefusalScene.pod(world, pod)));
        require(Math.abs(litres - 2f) < 0.01f, "two clicks on BUY 1 L should buy 2 litres, the tank holds " + litres);
    }

    private static void aDoubleClickOnRestoreRestoresOne(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        List<UUID> wrecks = server.computeOnServer(world -> {
            List<UUID> made = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                PodEntity wreck = TestEntities.create(PodRegistry.POD, world.overworld());
                wreck.setPos(RefusalScene.player(world).position().add(3 * i - 3, 0, 4));
                world.overworld().addFreshEntity(wreck);
                PodComponents.register(wreck, RefusalScene.charter(world));
                wreck.damageHull(wreck.maxHull());
                made.add(wreck.getUUID());
            }
            return made;
        });
        RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);

        doubleClickInOneFrame(context, spot(context, "RESTORE"));
        expectRestored(context, server, wrecks, 1, "a double click before the answer");

        Spot restore = spot(context, "RESTORE");
        click(context, restore, false);
        context.waitTicks(ANSWERED_TICKS);
        click(context, restore, true);
        expectRestored(context, server, wrecks, 2, "a double click across the answer");
    }

    private static Spot spot(ClientGameTestContext context, String label) {
        ClientWait.until(
                context,
                "the button " + label,
                client -> client.gui.screen() != null
                        && RefusalScene.button(client, label).isPresent(),
                RefusalScene::said);
        return context.computeOnClient(client -> {
            Button button = RefusalScene.button(client, label).orElseThrow();
            return new Spot(button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0);
        });
    }

    /** A double click whose two clicks are taken in one client task, so no answer can come between. */
    private static void doubleClickInOneFrame(ClientGameTestContext context, Spot at) {
        context.runOnClient(client -> {
            require(press(at, false), "the first click should be taken");
            press(at, true);
        });
    }

    /** A double click whose second click comes after the first one's answer. */
    private static void doubleClickAcrossTheAnswer(ClientGameTestContext context, Spot at) {
        click(context, at, false);
        context.waitTicks(ANSWERED_TICKS);
        click(context, at, true);
        context.waitTicks(ANSWERED_TICKS);
    }

    /** Two clicks of the real mouse, as a player makes them. */
    private static void twoClicks(ClientGameTestContext context, Spot at) {
        ClientCursor.moveTo(context, at.x(), at.y());
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
    }

    private static void click(ClientGameTestContext context, Spot at, boolean doubleClick) {
        context.runOnClient(client -> press(at, doubleClick));
    }

    private static boolean press(Spot at, boolean doubleClick) {
        return RefusalScene.screen(Minecraft.getInstance())
                .mouseClicked(
                        new MouseButtonEvent(at.x(), at.y(), new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)),
                        doubleClick);
    }

    private static void expectTier(
            ClientGameTestContext context, TestServerContext server, UUID pod, int tier, String after) {
        context.waitTicks(ANSWERED_TICKS);
        int held = server.computeOnServer(
                world -> PodComponents.partOf(RefusalScene.pod(world, pod), ComponentTrack.SCANNER)
                        .map(PartLabel::tier)
                        .orElse(0));
        String refused = context.computeOnClient(RefusalScene::refusals);
        require(
                held == tier && refused.isEmpty(),
                after + " should leave tier " + tier + " and no refusal: tier " + held + ", '" + refused + "'");
    }

    private static void expectRestored(
            ClientGameTestContext context, TestServerContext server, List<UUID> wrecks, int count, String after) {
        context.waitTicks(ANSWERED_TICKS);
        long restored = server.computeOnServer(world -> wrecks.stream()
                .filter(id -> !Wrecks.isWreck(RefusalScene.pod(world, id)))
                .count());
        String refused = context.computeOnClient(RefusalScene::refusals);
        require(
                restored == count && refused.isEmpty(),
                after + " should leave " + count + " restored and no refusal: " + restored + ", '" + refused + "'");
    }
}
