package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterSidebar;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarHud;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarKeys;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.layer.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.market.LinesButton;
import io.github.pkeppeler.deepcharter.client.market.OrderRowButton;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.market.ProcessorView;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.Brickworks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.MoneyLine;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.ProcessorScreens;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.VanillaHudRows;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

/**
 *  Client GameTest for #2272, #2266 and #2277, on the narrowest GUI (320 x 240) with a charter of a 14-character name
 * that owes a five-figure debt. The charter accounts sidebar stays off with one charter, B says why and changes
 * nothing, and it comes and goes as a second charter does; while it is drawn with the player's own row the money line
 * is off, and back when B hides it or that row is missing. The money line says what is owed on its own row, clear of
 * vanilla's HUD, on foot and in the seat, on one row where the GUI is wide enough, and without the word for a six-
 * figure debt. The ore processor, with the Brickworks awake, says on both sell buttons and the work order how the
 * money divides, after a sale and after a reward what came of it, and at the last of the debt the real figures and
 * then the plain screen.
 */
public class DebtMoneyClientTest implements FabricClientGameTest {
    private static final String NAME = "Fourteen Chars";
    private static final long DEBT = 99_999;
    private static final int[] NARROW = {640, 480};
    private static final int[] WIDE = {1280, 720};
    private static final int GUI_SCALE = 2;
    private static final int LAWRENCIUM = 7;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            window(context, NARROW);
            BlockPos processor = singleplayer.getServer().computeOnServer(DebtMoneyClientTest::setUp);
            ClientWait.until(
                    context,
                    "the charter on the client",
                    client -> !MoneyLine.read(client).isEmpty());

            try {
                CharterSidebarHud.setHidden(false);
                sidebarWithOneCharterAndTwo(context, singleplayer);
                noFigureShowsTwice(context, singleplayer);
                // Three charters from here on: hidden, so that the money line is there to be read.
                CharterSidebarHud.setHidden(true);
                lineInDebt(context, singleplayer);
                lineInTheSeat(context, singleplayer);
                processorInDebt(context, singleplayer, processor);
                aSixFigureDebtKeepsClear(context, singleplayer);
                aCutDebtRowIsSaidOnTheLine(context, singleplayer);
            } finally {
                CharterSidebarHud.setHidden(false);
                context.setScreen(() -> null);
                context.getInput().resizeWindow(854, 480);
            }
        }
    }

    private static void sidebarWithOneCharterAndTwo(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        ClientWait.until(context, "one charter's row on the client", client -> rows(client) == 1);
        expectSidebar(context, false, "with one charter");
        context.getInput().pressKey(CharterSidebarKeys.TOGGLE);
        ClientWait.until(
                context,
                "B saying the accounts need two charters",
                client -> overlayKey(client).equals("message.deepcharter.charter.sidebar_one_charter"));
        require(!context.computeOnClient(client -> CharterSidebarHud.hidden()), "B with one charter hides nothing");

        singleplayer.getServer().runOnServer(server -> {
            require(Charters.found(server, UUID.randomUUID(), "Night Shift").isEmpty(), "founding should succeed");
        });
        ClientWait.until(context, "the second charter's row", client -> rows(client) == 2);
        expectSidebar(context, true, "with two charters, with no rejoin");

        // What a dissolved charter's row leaving looks like on the client.
        singleplayer.getServer().runOnServer(server -> {
            Charter other = Charters.findByName(server, "Night Shift").orElseThrow();
            server.getScoreboard()
                    .resetSinglePlayerScore(
                            CharterSidebar.holder(other), CharterSidebar.objective(server.getScoreboard()));
        });
        ClientWait.until(context, "the second row gone", client -> rows(client) == 1);
        expectSidebar(context, false, "when the second charter's row goes");
    }

    private static void noFigureShowsTwice(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            require(Charters.found(server, UUID.randomUUID(), "Day Shift").isEmpty(), "founding should succeed");
            require(TestMoney.borrow(server, charter(server).id(), 7).isEmpty(), "borrowing should succeed");
        });
        ClientWait.until(context, "three rows again", client -> rows(client) == 3);
        ClientWait.until(
                context,
                "the money line stepping aside for the sidebar",
                client -> MoneyLine.read(client).isEmpty(),
                MoneyLine::read);
        expectSidebar(context, true, "with the player's charter on it");
        ScreenInk.shot(context, "debt-two-charters-sidebar-on-320x240");
        context.getInput().pressKey(CharterSidebarKeys.TOGGLE);
        ClientWait.until(
                context,
                "the money line back with the sidebar hidden",
                client -> MoneyLine.read(client).equals("$0  owes $7"),
                MoneyLine::read);
        ScreenInk.shot(context, "debt-two-charters-sidebar-off-320x240");
        context.getInput().pressKey(CharterSidebarKeys.TOGGLE);
        ClientWait.until(
                context, "the line off again", client -> MoneyLine.read(client).isEmpty());

        // The sidebar is up but does not list the player's charter.
        singleplayer.getServer().runOnServer(server -> {
            var objective = CharterSidebar.objective(server.getScoreboard());
            server.getScoreboard().resetSinglePlayerScore(CharterSidebar.holder(charter(server)), objective);
        });
        ClientWait.until(context, "the own row gone", client -> rows(client) == 2);
        ClientWait.until(
                context,
                "the money line back with the own row missing",
                client -> MoneyLine.read(client).equals("$0  owes $7"),
                MoneyLine::read);
        expectSidebar(context, true, "without the player's charter");
        // Pays the $7 and puts every row back.
        singleplayer.getServer().runOnServer(server -> {
            require(TestMoney.sell(server, charter(server).id(), 14).isEmpty(), "selling should succeed");
            require(TestMoney.spend(server, charter(server).id(), 7).isEmpty(), "spending should succeed");
        });
        ClientWait.until(context, "the rows back", client -> rows(client) == 3);
    }

    private static void lineInTheSeat(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            require(player.startRiding(parkedPod(server)), "the player should mount the pod");
        });
        ClientWait.until(
                context,
                "the pilot seated",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
        expectLine(context, List.of("$0", "owes $" + Money.format(DEBT)), "in the seat");
        ScreenInk.shot(context, "debt-money-line-seated-320x240");
        singleplayer.getServer().runOnServer(server -> player(server).stopRiding());
        ClientWait.until(
                context, "the pilot out", client -> ClientSession.player(client).getVehicle() == null);
    }

    private static void aSixFigureDebtKeepsClear(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(server -> require(
                        TestMoney.borrow(server, charter(server).id(), 100_000).isEmpty(), "borrowing should succeed"));
        ClientWait.until(
                context,
                "the six-figure debt",
                client -> MoneyLine.read(client).endsWith("-$100,000"),
                MoneyLine::read);
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            HudKeepClear.Rect box =
                    AccountHud.placed(client, width, height).orElseThrow().box();
            requireClearOfVanilla(box, width, height, "six figures");
        });
    }

    /**
     * Eight charters in debt are sixteen rows and the sidebar draws fifteen, so the poorest charter's debt row is cut.
     * The line then says just that debt, and at six figures without the word, clear of the hearts.
     */
    private static void aCutDebtRowIsSaidOnTheLine(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL);
            for (int crew = 1; Charters.allOrThrow(server).size() < 8; crew++) {
                require(
                        Charters.found(server, UUID.randomUUID(), "Crew " + crew)
                                .isEmpty(),
                        "founding should succeed");
            }
            for (Charter other : Charters.allOrThrow(server)) {
                if (!other.name().equals(NAME)) {
                    require(TestMoney.deposit(server, other.id(), 1_000_000).isEmpty(), "depositing should succeed");
                    require(TestMoney.borrow(server, other.id(), 1).isEmpty(), "borrowing should succeed");
                }
            }
        });
        // At 320 wide fifteen rows reach the objective line, and the sidebar steps aside for it, so it is hidden here.
        context.runOnClient(client -> ObjectiveHud.toggle());
        ClientWait.until(
                context,
                "the objective line hidden",
                client -> ObjectiveHud.shown(client).isEmpty());
        CharterSidebarHud.setHidden(false);
        ClientWait.until(context, "eight charters' rows", client -> rows(client) == 8);
        ClientWait.until(
                context,
                "the line saying the debt the sidebar cut",
                client -> MoneyLine.read(client).equals("-$100,000"),
                MoneyLine::read);
        expectSidebar(context, true, "with the player's debt row cut");
        expectLine(context, List.of("-$100,000"), "with the debt row cut");
        ScreenInk.shot(context, "debt-money-line-debt-row-cut-320x240");
        context.runOnClient(client -> ObjectiveHud.toggle());
    }

    private static void lineInDebt(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        require(
                context.computeOnClient(MoneyLine::read).equals("$0"),
                "with no debt the line is the balance alone at 320 wide, got "
                        + context.computeOnClient(MoneyLine::read));
        singleplayer
                .getServer()
                .runOnServer(server -> require(
                        TestMoney.borrow(server, charter(server).id(), DEBT).isEmpty(), "borrowing should succeed"));
        String owes = "owes $" + Money.format(DEBT);
        ClientWait.until(
                context,
                "the line saying what is owed",
                client -> MoneyLine.read(client).equals("$0  " + owes),
                MoneyLine::read);
        expectLine(context, List.of("$0", owes), "on 320 x 240");
        ScreenInk.shot(context, "debt-money-line-320x240");
        context.setScreen(() -> new ChatScreen("", false));
        expectLine(context, List.of("$0", owes), "with chat open");
        ScreenInk.shot(context, "debt-money-line-chat-open-320x240");
        context.setScreen(() -> null);
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TORCH, 16)));
        ClientWait.until(
                context,
                "the off-hand item",
                client -> !ClientSession.player(client).getOffhandItem().isEmpty());
        expectLine(context, List.of("$0", owes), "with an off-hand item");
        ScreenInk.shot(context, "debt-money-line-off-hand-320x240");
        window(context, WIDE);
        expectLine(context, List.of(NAME + "  $0  " + owes), "on 640 x 360");
        ScreenInk.shot(context, "debt-money-line-640x360");
        window(context, NARROW);
    }

    private static void processorInDebt(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos processor) {
        OreProcessorScreen screen = ProcessorScreens.open(context, processor);
        long carried = (long) OreType.LAWRENCIUM.value() * LAWRENCIUM;
        long hold = (long) OreType.GOLDIUM.value() + OreType.PLATINIUM.value();
        require(carried >= 10_000 && carried < 2 * DEBT, "the carried sale is five figures: " + carried);
        ProcessorView.Sales sales = context.computeOnClient(client ->
                screen.view().feature(ProcessorView.class).orElseThrow().sales());
        require(
                sales.cargo() == hold && sales.carried() == carried,
                "the view carries the pod's " + hold + " and the pack's " + carried + ", got " + sales);
        expectButton(context, screen, "SELL ALL POD CARGO", hold, DEBT);
        expectButton(context, screen, "SELL ALL CARRIED CARGO", carried, DEBT);
        expectOrderSplit(context, screen, "$300 TO YOU, $300 TO DEBT");
        expectFits(context, screen, "before the sale");
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.takeScreenshot("debt-processor-before-320x240");

        context.clickScreenButton("SELL ALL CARRIED CARGO");
        long toDebt = (carried + 1) / 2;
        long owed = DEBT - toDebt;
        expectResult(
                context,
                screen,
                "SOLD $" + Money.format(carried) + ": $" + Money.format(carried - toDebt) + " TO YOU, $"
                        + Money.format(toDebt) + " TO DEBT. $" + Money.format(owed) + " OWED.");
        ClientWait.until(
                context,
                "the line with less owed",
                client -> MoneyLine.read(client).endsWith("owes $" + Money.format(owed)),
                MoneyLine::read);
        expectFits(context, screen, "after the sale");
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.takeScreenshot("debt-processor-after-320x240");

        // A completing delivery pays the order's reward, divided the same way.
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            for (int i = 0; i < 10; i++) {
                player.getInventory().add(OreRegistry.stack(OreType.BRONZIUM));
            }
        });
        OreProcessorScreen again = ProcessorScreens.open(context, processor);
        showOrderRows(context, again);
        context.clickScreenButton("DELIVER BRONZIUM");
        long left = owed - 300;
        ClientWait.until(
                context,
                "the screen saying how the reward divided",
                client -> again.typewriter()
                        .text()
                        .equals("PAID $600: $300 TO YOU, $300 TO DEBT. $" + Money.format(left) + " OWED."),
                client -> again.typewriter().text());
        context.setScreen(() -> null);

        // The last of the debt, less than half of a sale: the real figures, then a screen with no split.
        long iron = 8L * OreType.IRONIUM.value();
        require(iron / 2 > 100, "half of the iron is more than the $100 left: " + iron);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            Charter charter = charter(server);
            require(
                    TestMoney.sell(server, charter.id(), 2 * (charter.debt() - 100))
                            .isEmpty(),
                    "selling");
            for (int i = 0; i < 8; i++) {
                player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            }
        });
        ClientWait.until(context, "$100 left", client -> MoneyLine.read(client).endsWith("owes $100"), MoneyLine::read);
        OreProcessorScreen last = ProcessorScreens.open(context, processor);
        expectButton(context, last, "SELL ALL CARRIED CARGO", iron, 100);
        context.clickScreenButton("SELL ALL CARRIED CARGO");
        expectResult(
                context,
                last,
                "SOLD $" + Money.format(iron) + ": $" + Money.format(iron - 100)
                        + " TO YOU, $100 TO DEBT. DEBT CLEARED.");
        require(
                context.computeOnClient(client -> splits(last).isEmpty()),
                "with no debt no button says a split, got " + context.computeOnClient(client -> splits(last)));
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.takeScreenshot("debt-processor-cleared-320x240");
        context.setScreen(() -> null);
        ClientWait.until(
                context,
                "the plain line back",
                client -> !MoneyLine.read(client).contains("owes"),
                MoneyLine::read);
    }

    private static void expectResult(ClientGameTestContext context, OreProcessorScreen screen, String result) {
        ClientWait.until(
                context,
                "the screen saying " + result,
                client -> screen.typewriter().text().equals(result)
                        && screen.typewriter().done(),
                client -> screen.typewriter().text());
    }

    /** The sell button {@code label} says the total and both figures, each with its "TO", before the press. */
    private static void expectButton(
            ClientGameTestContext context, OreProcessorScreen screen, String label, long total, long debt) {
        long toDebt = Math.min(debt, (total + 1) / 2);
        List<String> lines = context.computeOnClient(client -> sellButtons(screen)
                .filter(button -> button.getMessage().getString().equals(label))
                .findFirst()
                .map(LinesButton::lines)
                .orElse(List.of()));
        String said = String.join(" ", lines);
        require(
                said.startsWith(label)
                        && said.contains("$" + Money.format(total))
                        && said.contains("$" + Money.format(total - toDebt) + " TO YOU")
                        && said.contains("$" + Money.format(toDebt) + " TO DEBT"),
                label + " says the split of " + total + " before the press, got " + lines);
    }

    /** Puts the work order rows on screen: behind WORK ORDERS where the main sheet has no room for one. */
    private static void showOrderRows(ClientGameTestContext context, OreProcessorScreen screen) {
        if (context.computeOnClient(client -> orderRows(screen).isEmpty())) {
            context.clickScreenButton("WORK ORDERS");
        }
    }

    private static void expectOrderSplit(ClientGameTestContext context, OreProcessorScreen screen, String split) {
        boolean behind = context.computeOnClient(client -> orderRows(screen).isEmpty());
        showOrderRows(context, screen);
        List<String> lines =
                context.computeOnClient(client -> orderRows(screen).getFirst().lines());
        require(lines.size() == 3 && lines.get(2).equals(split), "the order row says " + split + ", got " + lines);
        if (behind) {
            expectFits(context, screen, "the order sheet");
            context.clickScreenButton("BACK");
        }
    }

    private static List<OrderRowButton> orderRows(OreProcessorScreen screen) {
        return screen.children().stream()
                .filter(OrderRowButton.class::isInstance)
                .map(OrderRowButton.class::cast)
                .toList();
    }

    /** The second line of each sell button that has one. */
    private static List<String> splits(OreProcessorScreen screen) {
        return sellButtons(screen).map(button -> button.lines().get(1)).toList();
    }

    /** The sell buttons of more than one line; an order row is a subclass, so the class is matched exactly. */
    private static Stream<LinesButton> sellButtons(OreProcessorScreen screen) {
        return screen.children().stream()
                .filter(child -> child.getClass() == LinesButton.class)
                .map(LinesButton.class::cast);
    }

    private static void expectFits(ClientGameTestContext context, OreProcessorScreen screen, String when) {
        require(context.computeOnClient(client -> screen.layoutFits()), "the processor's sheet " + when);
        ClientChecks.requireNone(when, context.computeOnClient(client -> {
            var buttons = ClientChecks.buttons(screen);
            var under = DrawnText.of(screen).stream()
                    .flatMap(drawn ->
                            ClientChecks.textUnderButton(
                                    "line", drawn.box().x(), drawn.box().y(), drawn.text(), buttons)
                                    .stream())
                    .findFirst();
            return under.or(() -> buttons.stream()
                    .flatMap(
                            button -> ClientChecks.buttonLeavesScreen(screen, button)
                                    .or(() -> ClientChecks.widgetOverlaps(button, buttons))
                                    .stream())
                    .findFirst());
        }));
    }

    private static void expectSidebar(ClientGameTestContext context, boolean shown, String when) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            require(
                    CharterSidebarHud.drawn(client, width, height) == shown,
                    when + ": the sidebar is " + (shown ? "" : "not ") + "drawn");
            require(
                    CharterSidebarHud.box(client, width, height).isPresent() == shown,
                    when + ": the sidebar keeps room only when it shows");
        });
    }

    /** The money line's rows, its place clear of vanilla's status rows, hotbar and crosshair, and chat. */
    private static void expectLine(ClientGameTestContext context, List<String> rows, String when) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            AccountHud.Placed placed = AccountHud.placed(client, width, height).orElseThrow();
            List<String> drawn =
                    placed.rows().stream().map(Component::getString).toList();
            require(drawn.equals(rows), when + ": the money line reads " + rows + ", got " + drawn);
            HudKeepClear.Rect box = placed.box();
            require(box.bottom() <= height && box.right() <= width, when + ": the line leaves the GUI: " + box);
            requireClearOfVanilla(box, width, height, when);
            require(!box.overlaps(VanillaHudRows.chatInput(width, height)), when + ": on chat's input box " + box);
        });
    }

    private static void requireClearOfVanilla(HudKeepClear.Rect box, int width, int height, String when) {
        require(
                VanillaHudRows.clashes(box, width, height).isEmpty(),
                when + ": " + box + " runs into " + VanillaHudRows.clashes(box, width, height));
    }

    private static int rows(Minecraft client) {
        return CharterSidebarHud.objective(client)
                .map(objective -> (int) objective.getScoreboard().listPlayerScores(objective).stream()
                        .filter(entry -> CharterSidebar.isCharterRow(entry.owner()))
                        .count())
                .orElse(0);
    }

    private static Charter charter(MinecraftServer server) {
        return Charters.findByName(server, NAME).orElseThrow();
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static PodEntity parkedPod(MinecraftServer server) {
        ServerPlayer player = player(server);
        return server.overworld()
                .getEntitiesOfClass(PodEntity.class, player.getBoundingBox().inflate(8))
                .getFirst();
    }

    private static BlockPos setUp(MinecraftServer server) {
        ServerPlayer player = player(server);
        require(Charters.found(server, player.getUUID(), NAME).isEmpty(), "founding should succeed");
        BlockPos processor = player.blockPosition().relative(Direction.EAST, 2);
        server.overworld()
                .setBlock(processor, TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(), 3);
        TownPowers.switchOn(server);
        Brickworks.wake(server);
        PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
        pod.setPos(player.position().add(0, 0, 4));
        server.overworld().addFreshEntity(pod);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.PLATINIUM));
        for (int i = 0; i < LAWRENCIUM; i++) {
            player.getInventory().add(OreRegistry.stack(OreType.LAWRENCIUM));
        }
        return processor;
    }

    private static void window(ClientGameTestContext context, int[] size) {
        context.getInput().resizeWindow(size[0], size[1]);
        context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
        ClientWait.until(
                context,
                "the GUI at scale 2 on " + size[0] + "x" + size[1],
                client -> client.getWindow().getGuiScale() == GUI_SCALE
                        && client.getWindow().getGuiScaledWidth() == size[0] / GUI_SCALE
                        && client.getWindow().getGuiScaledHeight() == size[1] / GUI_SCALE);
    }

    private static String overlayKey(Minecraft client) {
        Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
        return line != null && line.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }
}
