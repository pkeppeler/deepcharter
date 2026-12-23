package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterSidebar;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarHud;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarKeys;
import io.github.pkeppeler.deepcharter.client.layer.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.market.LinesButton;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.VanillaHudRows;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for #2272, #2266 and #2277, on the narrowest GUI (320 x 240) with a charter of a 14-character name
 * that owes a five-figure debt. The money line says what is owed on its own row, clear of vanilla's HUD, and on one row
 * where the GUI is wide enough. The charter accounts sidebar stays off with one charter, B says why and changes
 * nothing, and it comes and goes as a second charter does. The ore processor says on its sell buttons how a sale
 * divides, and after the press how it did; a sale that clears the debt shows the real figures and then the plain
 * screen.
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
                    client -> AccountHud.text().isPresent());

            try {
                CharterSidebarHud.setHidden(false);
                sidebarWithOneCharterAndTwo(context, singleplayer);
                lineInDebt(context, singleplayer);
                processorInDebt(context, singleplayer, processor);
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

    private static void lineInDebt(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        require(
                context.computeOnClient(client -> line()).equals(NAME + "  $0"),
                "with no debt the line is name and balance, got " + context.computeOnClient(client -> line()));
        singleplayer
                .getServer()
                .runOnServer(server -> require(
                        Charters.borrow(server, charter(server).id(), DEBT).isEmpty(), "borrowing should succeed"));
        String owes = "owes $" + Money.format(DEBT);
        ClientWait.until(
                context,
                "the line saying what is owed",
                client -> line().equals(NAME + "  $0  " + owes),
                client -> "line " + line());
        expectLine(context, List.of("$0", owes), "on 320 x 240");
        ScreenInk.shot(context, "debt-money-line-320x240");
        window(context, WIDE);
        expectLine(context, List.of(NAME + "  $0  " + owes), "on 640 x 360");
        ScreenInk.shot(context, "debt-money-line-640x360");
        window(context, NARROW);
    }

    private static void processorInDebt(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos processor) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
        ClientWait.screen(context, OreProcessorScreen.class);
        OreProcessorScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
        ClientWait.until(
                context,
                "the processor screen typed out",
                client -> screen.typewriter().done(),
                client -> screen.typewriter().text());
        long carried = (long) OreType.LAWRENCIUM.value() * LAWRENCIUM;
        require(carried >= 10_000 && carried < 2 * DEBT, "the carried sale is five figures: " + carried);
        long toDebt = (carried + 1) / 2;
        String split = "$" + Money.format(carried - toDebt) + " YOU, $" + Money.format(toDebt) + " DEBT";
        String split2 = "$" + Money.format(carried - toDebt) + " TO YOU, $" + Money.format(toDebt) + " TO DEBT";
        List<String> buttons = context.computeOnClient(client -> splits(screen));
        require(
                buttons.size() == 1
                        && (buttons.getFirst().endsWith(split)
                                || buttons.getFirst().endsWith(split2)),
                "SELL ALL CARRIED CARGO says " + split + " before the press, got " + buttons);
        expectFits(context, screen, "before the sale");
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.takeScreenshot("debt-processor-before-320x240");

        context.clickScreenButton("SELL ALL CARRIED CARGO");
        long owed = DEBT - toDebt;
        String result = "SOLD $" + Money.format(carried) + ": $" + Money.format(carried - toDebt) + " TO YOU, $"
                + Money.format(toDebt) + " TO DEBT. $" + Money.format(owed) + " STILL OWED.";
        ClientWait.until(
                context,
                "the screen saying how the sale divided",
                client -> screen.typewriter().text().equals(result)
                        && screen.typewriter().done(),
                client -> screen.typewriter().text());
        ClientWait.until(
                context,
                "the line with less owed",
                client -> line().endsWith("owes $" + Money.format(owed)),
                client -> line());
        expectFits(context, screen, "after the sale");
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.takeScreenshot("debt-processor-after-320x240");

        // The last of the debt, less than half of the sale: the real figures, then the screen of a charter that owes
        // nothing.
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charter charter = charter(server);
            require(
                    Charters.sell(server, charter.id(), 2 * (charter.debt() - 100))
                            .isEmpty(),
                    "selling");
            player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
        });
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
        long iron = 8L * OreType.IRONIUM.value();
        require(iron / 2 > 100, "half of the iron is more than the $100 left: " + iron);
        String last = "$" + Money.format(iron - 100) + " YOU, $100 DEBT";
        String lastLong = "$" + Money.format(iron - 100) + " TO YOU, $100 TO DEBT";
        ClientWait.until(
                context,
                "the button showing the last of the debt",
                client -> splits(screen).stream().anyMatch(text -> text.endsWith(last) || text.endsWith(lastLong)),
                client -> String.join(" / ", splits(screen)));
        context.clickScreenButton("SELL ALL CARRIED CARGO");
        String cleared = "SOLD $" + Money.format(iron) + ": $" + Money.format(iron - 100)
                + " TO YOU, $100 TO DEBT. DEBT CLEARED.";
        ClientWait.until(
                context,
                "the screen saying the debt is cleared",
                client -> screen.typewriter().text().equals(cleared),
                client -> screen.typewriter().text());
        require(
                context.computeOnClient(client -> splits(screen).isEmpty()),
                "with no debt no button says a split, got " + context.computeOnClient(client -> splits(screen)));
        context.setScreen(() -> null);
        ClientWait.until(context, "the plain line back", client -> !line().contains("owes"), client -> line());
    }

    /** The second line of each sell button that has one. */
    private static List<String> splits(OreProcessorScreen screen) {
        return screen.children().stream()
                .filter(child -> child.getClass() == LinesButton.class)
                .map(child -> ((LinesButton) child).lines().get(1))
                .toList();
    }

    private static void expectFits(ClientGameTestContext context, OreProcessorScreen screen, String when) {
        require(context.computeOnClient(client -> screen.layoutFits()), "the processor's sheet " + when);
        ClientChecks.requireNone(when, context.computeOnClient(client -> {
            var buttons = ClientChecks.buttons(screen);
            return buttons.stream()
                    .flatMap(
                            button -> ClientChecks.buttonLeavesScreen(screen, button)
                                    .or(() -> ClientChecks.widgetOverlaps(button, buttons))
                                    .stream())
                    .findFirst();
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
            require(
                    VanillaHudRows.clashes(box, width, height).isEmpty(),
                    when + ": " + box + " runs into " + VanillaHudRows.clashes(box, width, height));
            require(!box.overlaps(VanillaHudRows.chatInput(width, height)), when + ": on chat's input box " + box);
        });
    }

    private static int rows(Minecraft client) {
        return CharterSidebarHud.objective(client)
                .map(objective -> (int) objective.getScoreboard().listPlayerScores(objective).stream()
                        .filter(entry -> CharterSidebar.isCharterRow(entry.owner()))
                        .count())
                .orElse(0);
    }

    private static String line() {
        return AccountHud.text().map(Component::getString).orElse("");
    }

    private static Charter charter(MinecraftServer server) {
        return Charters.findByName(server, NAME).orElseThrow();
    }

    private static BlockPos setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(Charters.found(server, player.getUUID(), NAME).isEmpty(), "founding should succeed");
        BlockPos processor = player.blockPosition().relative(Direction.EAST, 2);
        TerminalBlock.place(
                server.overworld(),
                processor,
                TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(),
                3);
        TownPowers.switchOn(server);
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
