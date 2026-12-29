package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.market.OrderRowButton;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.market.ProcessorView;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrdersView;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.Brickworks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ColonyChunks;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MoneyLine;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Client GameTest for #68: the account HUD shows the charter's balance, the processor screen opens, and each sell button sells
 * through the server so that both the HUD and the screen show the new balance.
 */
public class OreProcessorClientTest implements FabricClientGameTest {
    private static final String CHARTER = "Processor Test Charter";
    /** The widest brick line likely: two parked pods' full racks and a pack full of brick. */
    private static final ProcessorView.Bricks WIDEST_BRICKS =
            new ProcessorView.Bricks(48, 48, Optional.empty(), 36 * 64);

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            Scene scene = singleplayer.getServer().computeOnServer(OreProcessorClientTest::setUp);
            BlockPos processor = scene.processor();

            ClientWait.until(
                    context,
                    "the hud showing $0 cargo",
                    client -> hud(client).equals("$0"),
                    client -> "hud '" + hud(client) + "'");
            require(hud(context).equals("$0"), "the HUD shows an empty account, got '" + hud(context) + "'");

            shutBrickworksShowsNeitherOfItsServices(context, processor);
            singleplayer.getServer().runOnServer(Brickworks::wake);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
            ClientWait.screen(context, OreProcessorScreen.class);
            OreProcessorScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            ClientWait.until(
                    context,
                    "the processor screen finished typing",
                    client -> screen.typewriter().done(),
                    client -> "typewriter text '" + screen.typewriter().text() + "'");

            // #1445: the price list runs from the dearest ore down, in the order the values give.
            List<String> prices = context.computeOnClient(client -> screen.priceLines());
            List<String> names = OreType.byPrice().stream()
                    .map(ore -> Component.translatable(OreRegistry.item(ore).getDescriptionId())
                            .getString()
                            .toUpperCase(Locale.ROOT))
                    .toList();
            require(prices.size() == names.size(), "the screen prices every ore, got " + prices);
            // #1685: every label, price and the heading fit at the default window. With layer 4's ores (#2162) the
            // twelve lines outgrow the right column there, so PRICES takes its place (mechanics.md) and its sheet
            // holds the whole ladder.
            require(
                    context.computeOnClient(client -> screen.layoutFits()),
                    "the processor's sheet does not fit at the default window");
            require(
                    !context.computeOnClient(client -> screen.pricesInline()),
                    "the price list of " + prices.size() + " ores fits beside the buttons again: list it there,"
                            + " and drop this check");
            context.runOnClient(client -> client.gui.toastManager().clear());
            context.waitTicks(5);
            context.takeScreenshot("processor-default");
            context.clickScreenButton("PRICES");
            require(
                    context.computeOnClient(client -> screen.showingPrices() && screen.priceSheetFits()),
                    "PRICES opens a price sheet that fits at the default window");
            // The Directive toasts would cover the sheet in the still.
            context.runOnClient(client -> client.gui.toastManager().clear());
            context.waitTicks(5);
            context.takeScreenshot("processor-default-prices");
            context.clickScreenButton("BACK");
            // Escape on a sheet goes where its BACK does, and leaves the terminal open (#2736).
            context.clickScreenButton("PRICES");
            RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
            ClientWait.until(
                    context,
                    "the main sheet after Escape on the prices",
                    client -> client.gui.screen() == screen && !screen.showingPrices(),
                    client -> "screen " + client.gui.screen());
            fitsAtEveryWindow(context, screen);
            for (int i = 0; i < names.size(); i++) {
                require(
                        prices.get(i).startsWith(names.get(i) + " "),
                        "price line " + i + " is " + names.get(i) + ", got " + prices);
            }
            int dearest = Arrays.stream(OreType.values())
                    .mapToInt(OreType::value)
                    .max()
                    .orElseThrow();
            require(
                    prices.getFirst().endsWith("  $" + Money.format(dearest)),
                    "the dearest ore, at " + dearest + ", heads the price list, got " + prices);
            // The column writes a price as the ore's tooltip does, thousands separator and all.
            String cicatrium = "CICATRIUM  $" + Money.format(OreType.CICATRIUM.value());
            require(prices.contains(cicatrium), "a price line reads '" + cicatrium + "', got " + prices);

            long cargo = (long) OreType.GOLDIUM.value() + OreType.PLATINIUM.value();
            context.clickScreenButton("SELL ALL POD CARGO");
            ClientWait.until(
                    context,
                    "the hud showing the loaded cargo",
                    client -> hud(client).endsWith("$" + Money.format(cargo)),
                    client -> "hud '" + hud(client) + "'");
            require(
                    context.computeOnClient(client -> client.gui.screen() == screen),
                    "a sale updates the screen in place");
            require(
                    context.computeOnClient(client -> OreProcessorScreen.accountLine())
                            .equals("ACCOUNT $" + Money.format(cargo)),
                    "the screen shows the new balance, got '"
                            + context.computeOnClient(client -> OreProcessorScreen.accountLine()) + "'");

            long carried = (long) OreType.IRONIUM.value() + OreType.SILVERIUM.value();
            context.clickScreenButton("SELL ALL CARRIED CARGO");
            ClientWait.until(
                    context,
                    "the hud showing the carried ore added",
                    client -> hud(client).endsWith("$" + Money.format(cargo + carried)),
                    client -> "hud '" + hud(client) + "'");
            require(
                    hud(context).equals("$" + Money.format(cargo + carried)),
                    "the HUD shows the total, got '" + hud(context) + "'");
            int ore = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                return player.getInventory().countItem(OreRegistry.item(OreType.IRONIUM))
                        + player.getInventory().countItem(OreRegistry.item(OreType.SILVERIUM));
            });
            require(ore == 0, "the sold ore left the inventory, " + ore + " remain");

            // #313, #363: four spoil in the parked pod's bay become two slag brick in its rack, and the account is
            // not charged.
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            PodLining.modify(parkedPod(server, scene), state -> LiningStocks.withSpoil(state, 4)));
            context.clickScreenButton("MAKE SLAG BRICK");
            ClientWait.until(
                    context,
                    "two bricks in the rack",
                    () -> singleplayer
                                    .getServer()
                                    .computeOnServer(server -> PodLining.of(parkedPod(server, scene))
                                            .bricks())
                            == 2,
                    () -> "rack "
                            + singleplayer
                                    .getServer()
                                    .computeOnServer(server -> PodLining.of(parkedPod(server, scene))));
            require(
                    hud(context).equals("$" + Money.format(cargo + carried)),
                    "fusing is free, the HUD shows '" + hud(context) + "'");
            PodLining.State fused =
                    singleplayer.getServer().computeOnServer(server -> PodLining.of(parkedPod(server, scene)));
            require(fused.bricks() == 2 && fused.spoil() == 0, "four spoil make two bricks in the rack, got " + fused);
            // #1649: the result stays on screen: the rack and the pack as they are after the fuse.
            String rack = "RACK 2/" + PodLining.rackSize(0);
            ClientWait.until(
                    context,
                    "the brick line showing '" + rack + "' and an empty pack",
                    client -> screen.bricksLine().contains(rack)
                            && screen.bricksLine().contains("PACK 0"),
                    client -> "brick line '" + screen.bricksLine() + "'");

            // #470: forty-eight spoil are two salvage crates in the pack, and the account is not charged.
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            PodLining.modify(parkedPod(server, scene), state -> LiningStocks.withSpoil(state, 48)));
            context.clickScreenButton("PRESS CRATE");
            ClientWait.until(
                    context,
                    "two crates in the pack",
                    () -> singleplayer
                                    .getServer()
                                    .computeOnServer(server -> server.getPlayerList()
                                            .getPlayers()
                                            .getFirst()
                                            .getInventory()
                                            .countItem(SurfaceBlocks.SALVAGE_CRATE.asItem()))
                            == 2,
                    () -> "no crates in the pack");
            require(
                    hud(context).equals("$" + Money.format(cargo + carried)),
                    "pressing is free, the HUD shows '" + hud(context) + "'");
            int spoilLeft = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> PodLining.of(parkedPod(server, scene)).spoil());
            require(spoilLeft == 0, "forty-eight spoil press two crates and leave none, left " + spoilLeft);

            // #536: withdrawing moves cargo ore to the pack for no money. The ore is added after the screen's last
            // view, so the processor is opened again to refresh it.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = parkedPod(server, scene);
                for (int i = 0; i < 4; i++) {
                    pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.BRONZIUM));
                }
            });
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
            ClientWait.until(
                    context,
                    "the screen listing the Bronzium",
                    client -> screen.cargo().equals(List.of(new ProcessorView.Hold(OreType.BRONZIUM, 4))),
                    client -> "cargo " + screen.cargo());
            context.clickScreenButton("WITHDRAW ORE");
            ClientWait.until(
                    context,
                    "the withdraw list",
                    client -> screen.withdrawing(),
                    client -> "withdrawing " + screen.withdrawing());
            require(
                    context.computeOnClient(client -> screen.withdrawLines()).contains("BRONZIUM  4 IN CARGO"),
                    "the list shows the Bronzium in the cargo, got "
                            + context.computeOnClient(client -> screen.withdrawLines()));
            checkLayout(context, screen, "the withdraw list");
            context.clickScreenButton("TAKE ONE");
            ClientWait.until(
                    context,
                    "one Bronzium in the pack",
                    () -> carriedBronzium(singleplayer) == 1,
                    () -> "packed " + carriedBronzium(singleplayer));
            ClientWait.until(
                    context,
                    "the list showing three",
                    client -> screen.withdrawLines().contains("BRONZIUM  3 IN CARGO"),
                    client -> "lines " + screen.withdrawLines());
            context.clickScreenButton("TAKE ALL");
            ClientWait.until(
                    context,
                    "all four Bronzium in the pack",
                    () -> carriedBronzium(singleplayer) == 4,
                    () -> "packed " + carriedBronzium(singleplayer));
            ClientWait.until(
                    context,
                    "the list showing none",
                    client -> screen.cargo().isEmpty(),
                    client -> "cargo " + screen.cargo());
            require(
                    hud(context).equals("$" + Money.format(cargo + carried)),
                    "withdrawing is free, the HUD shows '" + hud(context) + "'");
            context.clickScreenButton("BACK");
            ClientWait.until(
                    context,
                    "the sheet back",
                    client -> !screen.withdrawing(),
                    client -> "withdrawing " + screen.withdrawing());
            context.clickScreenButton("WITHDRAW ORE");
            ClientWait.until(context, "the withdraw list again", client -> screen.withdrawing());
            RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
            ClientWait.until(
                    context,
                    "the main sheet after Escape on the withdraw list",
                    client -> client.gui.screen() == screen && !screen.withdrawing(),
                    client -> "screen " + client.gui.screen());
            singleplayer.getServer().runOnServer(server -> {
                Inventory pack = server.getPlayerList().getPlayers().getFirst().getInventory();
                for (int slot = 0; slot < pack.getContainerSize(); slot++) {
                    if (pack.getItem(slot).is(OreRegistry.item(OreType.BRONZIUM))) {
                        pack.setItem(slot, ItemStack.EMPTY);
                    }
                }
            });

            // #80: the work order is listed with no progress, and handing in ten Bronzium finishes it and restores the
            // Founder's hands.
            require(
                    context.computeOnClient(client -> screen.orderLines())
                            .equals(List.of("WORK ORDERS", "RESTORE THE FOUNDER'S HANDS", "0/10 BRONZIUM  PAYS $600")),
                    "the screen lists the work order, got " + context.computeOnClient(client -> screen.orderLines()));
            singleplayer.getServer().runOnServer(server -> {
                for (int i = 0; i < 10; i++) {
                    server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .getInventory()
                            .add(OreRegistry.stack(OreType.BRONZIUM));
                }
            });
            context.clickScreenButton("DELIVER BRONZIUM");
            ClientWait.until(
                    context,
                    "the last work order DONE",
                    client -> screen.orderLines().getLast().endsWith("DONE"),
                    client -> "order lines " + screen.orderLines());
            require(
                    singleplayer.getServer().computeOnServer(WorkOrdersTest::handsRestored),
                    "the Founder's hands are restored");
            singleplayer.getServer().runOnServer(ColonyChunks::removeHands);
            context.setScreen(() -> null);

            // #2207: a charter that has reached layer 2 reads that the shut office has more orders.
            singleplayer
                    .getServer()
                    .runOnServer(server -> Charters.recordDeepestPoint(
                            server,
                            Charters.charterOfOrThrow(
                                            server,
                                            server.getPlayerList()
                                                    .getPlayers()
                                                    .getFirst()
                                                    .getUUID())
                                    .orElseThrow()
                                    .id(),
                            LayerChain.topDepth(server.registryAccess(), 2)));
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
            ClientWait.screen(context, OreProcessorScreen.class);
            OreProcessorScreen shut =
                    context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            ClientWait.until(
                    context,
                    "the line about the shut office",
                    client -> shut.typewriter().done()
                            && String.join(" ", shut.drawnMoreOrders()).equals("MORE ORDERS: PERSONNEL OFFICE SHUT"),
                    client -> "more orders " + shut.drawnMoreOrders());
            context.takeScreenshot("processor-office-shut");
            theShutOfficeLineStaysOnAFullHdScreen(context, shut);
            context.setScreen(() -> null);

            // #188 and #2207: with the Personnel Office awake, the repeatable Morale Initiative is offered beside the
            // finished Founder's hands.
            singleplayer
                    .getServer()
                    .runOnServer(server -> BuildingPower.get(server).wake(Building.PERSONNEL_OFFICE, 0));
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
            ClientWait.screen(context, OreProcessorScreen.class);
            OreProcessorScreen two =
                    context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            ClientWait.until(
                    context,
                    "the second processor screen finished typing",
                    client -> two.typewriter().done(),
                    client -> "typewriter text '" + two.typewriter().text() + "'");
            // The sheet's four stacked buttons (WITHDRAW ORE is the fourth, #536) leave room for one order row at the
            // default window, so the finished order, listed after the open one, is on page 2.
            require(
                    context.computeOnClient(client -> two.orderLines())
                            .equals(List.of("ORDERS 1/2", "MORALE INITIATIVE", "0/10 SILVERIUM  PAYS $1,250")),
                    "the open order is on page 1, got " + context.computeOnClient(client -> two.orderLines()));
            require(
                    context.computeOnClient(client -> orderRows(two).stream()
                                    .map(row -> row.active)
                                    .toList())
                            .equals(List.of(true)),
                    "the open order's row is active");
            checkLayout(context, two, "the first of two orders");
            context.clickScreenButton(">");
            ClientWait.until(
                    context,
                    "page 2 of the orders",
                    client -> two.orderLines().equals(List.of("ORDERS 2/2", "RESTORE THE FOUNDER'S HANDS", "DONE")),
                    client -> "order lines " + two.orderLines());
            require(
                    context.computeOnClient(client -> orderRows(two).stream()
                                    .map(row -> row.active)
                                    .toList())
                            .equals(List.of(false)),
                    "the finished order's row is inactive");
            checkLayout(context, two, "the second of two orders");
            context.clickScreenButton("<");
            singleplayer.getServer().runOnServer(server -> {
                for (int i = 0; i < 25; i++) {
                    server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .getInventory()
                            .add(OreRegistry.stack(OreType.SILVERIUM));
                }
            });
            for (int round = 1; round <= 2; round++) {
                List<String> after =
                        List.of("ORDERS 1/2", "MORALE INITIATIVE  x" + round, "0/10 SILVERIUM  PAYS $1,250");
                context.clickScreenButton("DELIVER SILVERIUM");
                ClientWait.until(
                        context,
                        "the round counted in the order's title",
                        client -> two.orderLines().equals(after),
                        client -> "order lines " + two.orderLines());
            }
            int left = singleplayer
                    .getServer()
                    .computeOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .getInventory()
                            .countItem(OreRegistry.item(OreType.SILVERIUM)));
            require(left == 5, "two rounds take ten each from 25 Silverium and leave 5, left " + left);
            context.setScreen(() -> null);

            // Several more orders than rows: the screen shows what fits, bounded, and pages to the rest. 320 by 240 is
            // the smallest GUI.
            WorkOrdersView many =
                    new WorkOrdersView(true, List.of(entry(0), entry(1), entry(2), entry(3), entry(4)), false);
            TerminalView manyView = new TerminalView(
                    processor,
                    TerminalTypes.ORE_PROCESSOR.id(),
                    Optional.of(
                            new ProcessorView(many, List.of(), Optional.of(WIDEST_BRICKS), ProcessorView.Sales.NONE)),
                    List.of(),
                    PodChoice.NONE);
            for (int[] size : new int[][] {{427, 240}, {320, 240}}) {
                context.setScreen(() -> new OreProcessorScreen(manyView));
                OreProcessorScreen crowded =
                        context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
                context.runOnClient(client -> crowded.resize(size[0], size[1]));
                ClientWait.until(
                        context,
                        "the crowded screen finished typing",
                        client -> crowded.typewriter().done(),
                        client -> "typewriter text '" + crowded.typewriter().text() + "'");
                int rows = context.computeOnClient(client -> orderRows(crowded).size());
                require(
                        rows >= 1 && rows < 5,
                        "the rows are bounded by the room: " + rows + " of 5 at " + size[0] + " by " + size[1]);
                int pages = (5 + rows - 1) / rows;
                require(
                        context.computeOnClient(client -> crowded.orderLines().getFirst())
                                .equals("ORDERS 1/" + pages),
                        "the heading shows the page, got "
                                + context.computeOnClient(
                                        client -> crowded.orderLines().getFirst()));
                checkLayout(context, crowded, "page 1 at " + size[0] + " by " + size[1]);
                checkBrickLine(context, crowded, size[0] >= 427);
                for (int page = 2; page <= pages; page++) {
                    context.clickScreenButton(">");
                    String heading = "ORDERS " + page + "/" + pages;
                    ClientWait.until(
                            context,
                            "the crowded screen's first line at the heading",
                            client -> crowded.orderLines().getFirst().equals(heading),
                            client -> "order lines " + crowded.orderLines());
                    checkLayout(context, crowded, "page " + page + " at " + size[0] + " by " + size[1]);
                }
                require(
                        context.computeOnClient(client -> orderRows(crowded).size()) == 5 - (pages - 1) * rows,
                        "the last page holds the rest");
                require(
                        !context.computeOnClient(client -> ClientChecks.button(crowded, ">").active),
                        "no page after the last");
                context.clickScreenButton("<");
                ClientWait.until(
                        context,
                        "the crowded screen back on the previous page",
                        client -> crowded.orderLines().getFirst().equals("ORDERS " + (pages - 1) + "/" + pages),
                        client -> "order lines " + crowded.orderLines());
            }
            longOrderLeavesThePagerRoom(context, processor);
            withdrawListFits(context, processor);
            marksARackOverItsSize(context, processor);
            context.setScreen(() -> null);
        }
    }

    /**
     * #2217: at 320 wide, beside the longest order title, the pager and the page heading both fit: the heading falls
     * back to the page numbers.
     */
    private static void longOrderLeavesThePagerRoom(ClientGameTestContext context, BlockPos processor) {
        TerminalView view = new TerminalView(
                processor,
                TerminalTypes.ORE_PROCESSOR.id(),
                Optional.of(new ProcessorView(
                        new WorkOrdersView(
                                true,
                                List.of(new WorkOrdersView.Entry(WorkOrder.FOUNDERS_HANDS, 0, 0), entry(0)),
                                false),
                        List.of(),
                        Optional.of(WIDEST_BRICKS),
                        ProcessorView.Sales.NONE)),
                List.of(),
                PodChoice.NONE);
        context.setScreen(() -> new OreProcessorScreen(view));
        OreProcessorScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
        context.runOnClient(client -> screen.resize(320, 240));
        ClientWait.until(
                context,
                "the two-order screen finished typing",
                client -> screen.typewriter().done(),
                client -> "typewriter text '" + screen.typewriter().text() + "'");
        require(
                context.computeOnClient(client -> screen.orderLines().getFirst().equals("1/2")),
                "the heading beside a long order is the page numbers, got "
                        + context.computeOnClient(client -> screen.orderLines()));
        require(context.computeOnClient(client -> screen.layoutFits()), "the heading and pager fit at 320 by 240");
        context.setScreen(() -> null);
    }

    /**
     * #1616: every ore in the cargo, more than the withdraw list shows, so it scrolls and takes its bar. At 427 and at
     * 320 by 240, at every scroll position, no row's ore and count runs under a button, and no drawn line touches
     * another, and the heading, which wraps to three lines at 320, ends above the first row; and the buttons read the
     * same at every scroll position.
     */
    private static void withdrawListFits(ClientGameTestContext context, BlockPos processor) {
        TerminalView everyOre = new TerminalView(
                processor,
                TerminalTypes.ORE_PROCESSOR.id(),
                Optional.of(new ProcessorView(
                        new WorkOrdersView(true, List.of(), false),
                        OreType.byPrice().stream()
                                .map(ore -> new ProcessorView.Hold(ore, 9999))
                                .toList(),
                        Optional.of(WIDEST_BRICKS),
                        ProcessorView.Sales.NONE)),
                List.of(),
                PodChoice.NONE);
        for (int[] size : new int[][] {{427, 240}, {320, 240}}) {
            String when = "the withdraw list of every ore at " + size[0] + " by " + size[1];
            context.setScreen(() -> new OreProcessorScreen(everyOre));
            OreProcessorScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            context.runOnClient(client -> screen.resize(size[0], size[1]));
            context.clickScreenButton("WITHDRAW ORE");
            ClientWait.until(context, "the withdraw list", client -> screen.withdrawing());
            require(context.computeOnClient(client -> screen.scrollBar().isPresent()), when + ": the list scrolls");
            ClientChecks.requireNone(when, context.computeOnClient(client -> {
                Set<String> wordings = new LinkedHashSet<>();
                for (int first = 0; first < OreType.values().length; first++) {
                    ScreenScroll.scrollTo(screen, first);
                    Optional<String> problem = withdrawRowsProblem(screen);
                    if (problem.isPresent()) {
                        return Optional.of("scrolled to row " + first + ": " + problem.get());
                    }
                    wordings.add(ClientChecks.buttons(screen).stream()
                            .map(ClientChecks::labelOf)
                            .toList()
                            .toString());
                }
                // The wording is chosen for the whole list, so scrolling never changes a button's label.
                return wordings.size() == 1
                        ? Optional.<String>empty()
                        : Optional.of("the button labels change as the list scrolls: " + wordings);
            }));
        }
    }

    /** No drawn line is under a button or touches another drawn line. Client thread. */
    private static Optional<String> withdrawRowsProblem(OreProcessorScreen screen) {
        List<Button> buttons = ClientChecks.buttons(screen);
        List<DrawnText.Drawn> drawn = DrawnText.of(screen, -1, -1);
        // The rows start under the heading: a line that starts above the first row ends above it, wherever it sits
        // across the screen.
        int firstRow = buttons.stream().mapToInt(Button::getY).min().orElseThrow();
        for (DrawnText.Drawn line : drawn) {
            if (line.box().y() < firstRow && line.box().bottom() > firstRow) {
                return Optional.of("'" + line.shortText() + "' ends at "
                        + line.box().bottom() + ", below where the first row starts at " + firstRow);
            }
        }
        for (DrawnText.Drawn line : drawn) {
            for (Button button : buttons) {
                if (ClientChecks.overlaps(line.box(), ClientChecks.Box.of(button))) {
                    return Optional.of("'" + line.shortText() + "' runs under " + ClientChecks.labelOf(button));
                }
            }
            for (DrawnText.Drawn other : drawn) {
                if (other != line && ClientChecks.overlaps(line.box(), other.box())) {
                    return Optional.of("'" + line.shortText() + "' touches '" + other.shortText() + "'");
                }
            }
        }
        return Optional.empty();
    }

    private static int carriedBronzium(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .getInventory()
                        .countItem(OreRegistry.item(OreType.BRONZIUM)));
    }

    /**
     * An entry of the crowded list: the Morale Initiative with {@code n} rounds done, so each row reads differently.
     */
    private static WorkOrdersView.Entry entry(int rounds) {
        return new WorkOrdersView.Entry(WorkOrder.MORALE_INITIATIVE, rounds, rounds);
    }

    /**
     * #1649: the brick line sits on the title's row, right of the title and inside the screen, in its long form on the
     * default window and its short form at 320 wide. Prints the measured widths.
     */
    private static void checkBrickLine(ClientGameTestContext context, OreProcessorScreen screen, boolean longForm) {
        String problem = context.computeOnClient(client -> {
            String title = screen.getTitle().getString().toUpperCase(Locale.ROOT);
            String line = screen.bricksLine();
            List<DrawnText.Drawn> drawn = DrawnText.of(screen);
            Optional<DrawnText.Drawn> titleText =
                    drawn.stream().filter(text -> text.text().equals(title)).findFirst();
            Optional<DrawnText.Drawn> lineText =
                    drawn.stream().filter(text -> text.text().equals(line)).findFirst();
            if (titleText.isEmpty() || lineText.isEmpty()) {
                return "the title '" + title + "' or the brick line '" + line + "' was not drawn";
            }
            System.out.println("[processor-bricks] screen " + screen.width + " wide: title "
                    + titleText.get().box() + ", brick line '" + line + "' "
                    + lineText.get().box());
            if (lineText.get().box().x() <= titleText.get().box().right()
                    || lineText.get().box().right() > screen.width) {
                return "the brick line " + lineText.get().box() + " overlaps the title "
                        + titleText.get().box() + " or leaves the " + screen.width + " px screen";
            }
            if (line.startsWith("SLAG BRICK") != longForm) {
                return "the brick line at " + screen.width + " wide should be the " + (longForm ? "long" : "short")
                        + " form, got '" + line + "'";
            }
            return "";
        });
        require(problem.isEmpty(), problem);
    }

    /**
     * #2311: a rack that holds more than it takes has the title row in the refusals' colour, and beside another pod it
     * is named. At both widths the row stays clear of the title, with the longest serial.
     */
    private static void marksARackOverItsSize(ClientGameTestContext context, BlockPos processor) {
        marksARackOverItsSize(context, processor, "PROSPECTOR-0001", "P-0001");
        marksARackOverItsSize(context, processor, "MOLE-0003", "MOLE-0003");
    }

    /** @param narrow the serial as the row has it at 320 wide */
    private static void marksARackOverItsSize(
            ClientGameTestContext context, BlockPos processor, String serial, String narrow) {
        for (boolean over : new boolean[] {true, false}) {
            ProcessorView.Bricks bricks = new ProcessorView.Bricks(
                    48, 72, over ? Optional.of(new ProcessorView.OverRack(serial, 48, 24)) : Optional.empty(), 36 * 64);
            TerminalView view = new TerminalView(
                    processor,
                    TerminalTypes.ORE_PROCESSOR.id(),
                    Optional.of(new ProcessorView(
                            new WorkOrdersView(true, List.of(), false),
                            List.of(),
                            Optional.of(bricks),
                            ProcessorView.Sales.NONE)),
                    List.of(),
                    PodChoice.NONE);
            for (int width : new int[] {427, 320}) {
                context.setScreen(() -> new OreProcessorScreen(view));
                context.runOnClient(client -> {
                    OreProcessorScreen screen = ClientSession.screen(client, OreProcessorScreen.class);
                    screen.resize(width, 240);
                    String title = screen.getTitle().getString().toUpperCase(Locale.ROOT);
                    String line = screen.bricksLine();
                    List<DrawnText.Drawn> drawn = DrawnText.of(screen);
                    DrawnText.Drawn row = drawn.stream()
                            .filter(text -> text.text().equals(line))
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("the row '" + line + "' was not drawn"));
                    DrawnText.Drawn head = drawn.stream()
                            .filter(text -> text.text().equals(title))
                            .findFirst()
                            .orElseThrow();
                    boolean amber = row.color() == CrtTuning.current().refusalColor();
                    require(amber == over, "'" + line + "' in the refusals' colour: " + amber);
                    require(
                            over
                                    ? line.startsWith(width == 320 ? narrow : serial) && line.contains("RACK 48/24")
                                    : line.contains("RACK 48/72"),
                            "a rack over its size is named with its labelled count, the row reads '" + line + "'");
                    require(
                            row.box().x() > head.box().right() && row.box().right() <= screen.width,
                            "'" + line + "' at " + row.box() + " leaves the title " + head.box() + " and the screen of "
                                    + width);
                });
            }
        }
        context.setScreen(() -> null);
    }

    /** Every button lies inside the screen, none overlaps another, and the order rows start under the account line. */
    private static void checkLayout(ClientGameTestContext context, OreProcessorScreen screen, String when) {
        Optional<String> problem = context.computeOnClient(client -> {
            List<Button> buttons = ClientChecks.buttons(screen);
            for (Button button : buttons) {
                Optional<String> buttonProblem = ClientChecks.buttonLeavesScreen(screen, button)
                        .or(() -> ClientChecks.widgetOverlaps(button, buttons));
                if (buttonProblem.isPresent()) {
                    return buttonProblem;
                }
            }
            for (OrderRowButton row : orderRows(screen)) {
                if (row.getY() < accountBottom(screen)) {
                    return Optional.of(row.lines().getFirst() + " starts above the account line");
                }
            }
            return Optional.<String>empty();
        });
        ClientChecks.requireNone(when, problem);
    }

    /** The order rows on screen, top to bottom: the screen adds them to its children in that order. */
    private static List<OrderRowButton> orderRows(OreProcessorScreen screen) {
        return screen.children().stream()
                .filter(OrderRowButton.class::isInstance)
                .map(OrderRowButton.class::cast)
                .toList();
    }

    /** The y below the account line as the screen draws it. */
    private static int accountBottom(OreProcessorScreen screen) {
        String account = OreProcessorScreen.accountLine();
        return DrawnText.of(screen).stream()
                .filter(drawn -> drawn.text().equals(account))
                .findFirst()
                .orElseThrow(() -> new AssertionError("the screen draws no account line '" + account + "'"))
                .box()
                .bottom();
    }

    /** #2206: before the Brickworks has power the sheet has no brick line and neither button, and still fits. */
    private static void shutBrickworksShowsNeitherOfItsServices(ClientGameTestContext context, BlockPos processor) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
        ClientWait.screen(context, OreProcessorScreen.class);
        OreProcessorScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
        require(
                context.computeOnClient(client -> screen.bricksLine().isEmpty()),
                "a shut Brickworks has no brick line");
        List<String> buttons = context.computeOnClient(client -> screen.children().stream()
                .filter(AbstractWidget.class::isInstance)
                .map(child -> ((AbstractWidget) child).getMessage().getString())
                .toList());
        require(
                !buttons.contains("MAKE SLAG BRICK") && !buttons.contains("PRESS CRATE"),
                "a shut Brickworks has neither button, the screen has " + buttons);
        require(context.computeOnClient(client -> screen.layoutFits()), "the sheet without them does not fit");
        context.setScreen(() -> null);
    }

    private record Scene(BlockPos processor, UUID pod) {}

    /**
     * The player founds a charter, carries two ores, and has a powered processor and a pod with two ores in its bay
     * beside them.
     */
    private static Scene setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(Charters.found(server, player.getUUID(), CHARTER).isEmpty(), "founding should succeed");
        BlockPos processor = player.blockPosition().relative(Direction.EAST, 2);
        TerminalBlock.place(
                server.overworld(),
                processor,
                TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(),
                3);
        TownPowers.switchOn(server);
        player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
        player.getInventory().add(OreRegistry.stack(OreType.SILVERIUM));
        PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
        pod.setPos(player.position().add(0, 0, 4));
        server.overworld().addFreshEntity(pod);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.PLATINIUM));
        return new Scene(processor, pod.getUUID());
    }

    /** The pod {@link #setUp} parked beside the processor. */
    private static PodEntity parkedPod(MinecraftServer server, Scene scene) {
        return TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
    }

    /**
     * #2207: at 1920 x 1080 and GUI scale 4 (480 x 270) the prices would sit over the line about the shut office, so
     * they fold behind their button and the line stays.
     */
    private static void theShutOfficeLineStaysOnAFullHdScreen(
            ClientGameTestContext context, OreProcessorScreen screen) {
        int scale = context.computeOnClient(client -> client.options.guiScale().get());
        try {
            context.getInput().resizeWindow(1920, 1080);
            context.runOnClient(client -> client.options.guiScale().set(4));
            context.runOnClient(client -> client.gui.toastManager().clear());
            // Frames at the new size, so that what is read was not drawn at the old one.
            context.waitTicks(10);
            require(context.computeOnClient(client -> screen.width) == 480, "the window should be 480 wide");
            require(
                    context.computeOnClient(client -> String.join(" ", screen.drawnMoreOrders()))
                            .equals("MORE ORDERS: PERSONNEL OFFICE SHUT"),
                    "the line about the shut office is drawn at 480 x 270, got "
                            + context.computeOnClient(client -> screen.drawnMoreOrders()));
            require(context.computeOnClient(client -> screen.layoutFits()), "the sheet does not fit at 480 x 270");
            context.takeScreenshot("processor-office-shut-480x270");
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.runOnClient(client -> client.options.guiScale().set(scale));
            context.waitTicks(5);
        }
    }

    private static String hud(ClientGameTestContext context) {
        return context.computeOnClient(OreProcessorClientTest::hud);
    }

    /** The money line as drawn: the balance alone here, where the charter's long name does not fit (#2272). */
    private static String hud(Minecraft client) {
        return MoneyLine.read(client);
    }

    /**
     * #1685, #1885: the sheet also fits at GUI scale 4 and at the smallest GUI the game supports (320 x 240, a 640 x
     * 480 window at scale 2): every label inside its button, the prices inside the right column or, where they do not
     * fit, PRICES and a sheet of their own. A still of each for the PR; then the default window comes back.
     */
    private static void fitsAtEveryWindow(ClientGameTestContext context, OreProcessorScreen screen) {
        int scale = context.computeOnClient(client -> client.options.guiScale().get());
        try {
            for (int[] size : new int[][] {{1708, 960, 4}, {640, 480, 2}}) {
                context.getInput().resizeWindow(size[0], size[1]);
                context.runOnClient(client -> client.options.guiScale().set(size[2]));
                // The Directive toasts would cover the left column in the still.
                context.runOnClient(client -> client.gui.toastManager().clear());
                context.waitTicks(5);
                String window = size[0] + "x" + size[1] + " GUI scale " + size[2];
                require(context.computeOnClient(client -> screen.layoutFits()), "the sheet does not fit at " + window);
                context.takeScreenshot("processor-%dx%d-gui%d".formatted(size[0], size[1], size[2]));
                boolean inline = context.computeOnClient(client -> screen.pricesInline());
                // The smallest GUI cannot hold the list beside the work orders, so the sheet path is always run there.
                require(size[2] != 2 || !inline, "the price list should go to its own sheet at " + window);
                if (!inline) {
                    context.clickScreenButton("PRICES");
                    require(
                            context.computeOnClient(client -> screen.showingPrices()),
                            "PRICES opens the price sheet at " + window);
                    require(
                            context.computeOnClient(client -> screen.priceSheetFits()),
                            "every price row on the sheet should lie inside the width and above BACK at " + window);
                    context.takeScreenshot("processor-%dx%d-gui%d-prices".formatted(size[0], size[1], size[2]));
                    context.clickScreenButton("BACK");
                }
            }
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.runOnClient(client -> client.options.guiScale().set(scale));
            context.waitTicks(5);
        }
    }
}
