package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarPaintScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarViews;
import io.github.pkeppeler.deepcharter.test.support.RepairRows;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.FuseSale;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import java.util.stream.Stream;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Client GameTest for #1645: every row a terminal sells says what it does before the player buys it. On the repair
 * station, the fuel pump, the upgrade terminal (#1693) and the hangar console, at the GUI size of an 854 by 480 window
 * (about 427 by 240) and at 320 by 240, the smallest GUI, each row carries the line {@code TerminalWares} holds for its
 * ware, the tip shows it for the row the pointer is on and for the row with the focus, and it wraps to a few rows
 * inside the content area, clear of the row it belongs to. Between them the rows show every line of the terminal's
 * wares (the soot rows, which need a pod parked at the station, are covered by {@code TerminalWaresTest} and the
 * evidence scenario).
 */
public class TerminalAboutClientTest implements FabricClientGameTest {
    private static final int[][] SIZES = {{427, 240}, {320, 240}};

    /** The wares a pod's soot adds to the repair station's list: no pod is parked in this test. */
    private static final Set<String> NEEDS_A_POD =
            Set.of(RepairStation.ware(RepairStation.SERVICE_ENGINE), RepairStation.ware(RepairStation.SCRAPE_FLUE));

    private static final List<HangarView> HANGAR_STATES = List.of(
            HangarViews.of(HangarView.MoleState.NONE, HangarView.PaintOffer.NO_POD, HangarView.Job.NONE),
            HangarViews.of(HangarView.MoleState.WRECKED, HangarView.PaintOffer.NO_POD, HangarView.Job.NONE),
            // The first tow offered, its button where the new Mole's was, and taken with the tug free.
            HangarViews.of(
                    HangarView.MoleState.WORKING,
                    HangarView.PaintOffer.NO_POD,
                    new HangarView.Job(HangarView.JobState.OFFERED, 199, false, true)),
            HangarViews.of(
                    HangarView.MoleState.WORKING,
                    HangarView.PaintOffer.NO_POD,
                    new HangarView.Job(HangarView.JobState.TAKEN, 199, true, true)));

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            for (int[] size : SIZES) {
                String at = " at " + size[0] + " by " + size[1];
                TerminalView station = view(TerminalTypes.REPAIR_STATION);
                context.setScreen(() -> new RepairStationScreen(station));
                RepairStationScreen repair =
                        context.computeOnClient(client -> ClientSession.screen(client, RepairStationScreen.class));
                context.runOnClient(client -> repair.resize(size[0], size[1]));
                ClientChecks.requireNone(
                        "the repair station" + at, context.computeOnClient(client -> repairProblem(repair)));

                TerminalView pump = view(TerminalTypes.FUEL_PUMP);
                context.setScreen(() -> new FuelPumpScreen(pump));
                FuelPumpScreen fuel =
                        context.computeOnClient(client -> ClientSession.screen(client, FuelPumpScreen.class));
                context.runOnClient(client -> fuel.resize(size[0], size[1]));
                ClientChecks.requireNone(
                        "the fuel pump" + at,
                        context.computeOnClient(client -> problem(
                                fuel,
                                fuel.tipBounds(),
                                fuel.tipReadouts(),
                                TerminalTypes.FUEL_PUMP,
                                // One button sells a can, then fills it: FuelPumpClientTest reads the second line.
                                Set.of(FuelPump.ware(FuelCan.FILL)))));

                checkUpgrade(context, size, at);

                // With no Mole yet, and with a wreck: its line is the longest status the tip must spare.
                for (HangarView state : HANGAR_STATES) {
                    TerminalView console = new TerminalView(
                            BlockPos.ZERO,
                            HangarTerminal.TYPE.id(),
                            Optional.<TerminalFeature>of(state),
                            List.of(),
                            PodChoice.NONE);
                    context.setScreen(() -> new HangarScreen(console));
                    HangarScreen hangar =
                            context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
                    context.runOnClient(client -> hangar.resize(size[0], size[1]));
                    // A wreck holds the player's one place, so no row sells a new Mole beside it, and the open job's
                    // button stands in that row's place.
                    Set<String> hidden = state.mole() == HangarView.MoleState.WRECKED
                                    || state.job().state() == HangarView.JobState.OFFERED
                            ? Set.of(HangarTerminal.ware(HangarTerminal.TAKE_MOLE))
                            : Set.of();
                    ClientChecks.requireNone(
                            "the hangar console (" + state.mole() + ")" + at,
                            context.computeOnClient(client -> problem(
                                    hangar, hangar.tipBounds(), hangar.tipReadouts(), HangarTerminal.TYPE, hidden)));
                }
            }
            checkPaintShopInDebt(context, world);
            context.setScreen(() -> null);
        }
    }

    /**
     * The upgrade terminal's track rows and tier rows each say what their track does (#1693), for every track, with no
     * fixed copy of the line on the page.
     */
    private static void checkUpgrade(ClientGameTestContext context, int[] size, String at) {
        List<UpgradeView.Slot> slots = Stream.of(ComponentTrack.values())
                .map(track -> new UpgradeView.Slot(track, 0, 0))
                .toList();
        TerminalView terminal = new TerminalView(
                BlockPos.ZERO,
                TerminalTypes.UPGRADE_TERMINAL.id(),
                Optional.<TerminalFeature>of(new UpgradeView(
                        Optional.of(new UpgradeView.Pod("PROSPECTOR-9999", 3, false, true, slots)),
                        false,
                        List.of())),
                List.of(),
                PodChoice.NONE);
        context.setScreen(() -> new UpgradeScreen(terminal));
        UpgradeScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        context.runOnClient(client -> screen.resize(size[0], size[1]));
        Set<String> seen = new HashSet<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            context.runOnClient(client -> UpgradeShown.reveal(screen, track));
            String name = context.computeOnClient(client -> Component.translatable(
                            "deepcharter.upgrade.track." + track.id())
                    .getString());
            context.clickScreenButton(name + "  T0");
            ClientChecks.requireNone(
                    "the upgrade terminal, " + track.id() + at,
                    context.computeOnClient(client -> upgradeProblem(screen, track, seen)));
        }
        Set<String> fuses = Stream.of(Building.values()).map(FuseSale::ware).collect(Collectors.toSet());
        ClientChecks.requireNone(
                "the upgrade terminal" + at,
                context.computeOnClient(client -> missing(TerminalTypes.UPGRADE_TERMINAL, seen, fuses)));
    }

    /** The rows of the chosen track say its line, the tip fits, and the page draws no copy of the line. */
    private static Optional<String> upgradeProblem(UpgradeScreen screen, ComponentTrack track, Set<String> seen) {
        String line = TerminalWares.about(TerminalTypes.UPGRADE_TERMINAL, UpgradeTerminal.ware(track))
                .getString();
        String view = ScannerViewKeys.OPEN.getTranslatedKeyMessage().getString();
        if (track == ComponentTrack.MAP_MEMORY && !line.contains(view)) {
            return Optional.of("the line names no bound key: " + line);
        }
        long saying = ClientChecks.buttons(screen).stream()
                .filter(button -> button instanceof CrtButton crt
                        && crt.about().map(Component::getString).equals(Optional.of(line)))
                .count();
        // The track's row, and at least one row of its column: a tier, or the find set's unlock line.
        if (saying < 2) {
            return Optional.of("only " + saying + " rows say '" + line + "'");
        }
        List<String> drawn = DrawnText.of(screen).stream()
                .map(DrawnText.Drawn::text)
                .toList();
        String first = line.substring(0, Math.min(20, line.length()));
        if (drawn.stream().anyMatch(text -> text.startsWith(first))) {
            return Optional.of("the page still draws the line '" + first + "' with no row pointed at");
        }
        return rowsProblem(screen, screen.tipBounds(), screen.tipReadouts(), seen);
    }

    /**
     * The paint shop of a charter in debt (#2196): it draws the debt under the account, and a paint's tip must cover no
     * readout.
     */
    private static void checkPaintShopInDebt(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            UUID player = server.getPlayerList().getPlayers().getFirst().getUUID();
            ClientChecks.require(Charters.found(server, player, "Paint Debtors").isEmpty(), "founding should succeed");
            Charter charter = Charters.charterOfOrThrow(server, player).orElseThrow();
            ClientChecks.require(TestMoney.borrow(server, charter.id(), 999_999).isEmpty(), "borrowing should succeed");
        });
        ClientWait.until(
                context,
                "the debt on the client",
                client -> ClientCharter.view().map(view -> view.debt() > 0).orElse(false),
                client -> "charter " + ClientCharter.view());
        PodChoice.Option pod = new PodChoice.Option(UUID.randomUUID(), "MOLE-0002", Optional.empty());
        TerminalView shop = new TerminalView(
                BlockPos.ZERO,
                HangarTerminal.TYPE.id(),
                Optional.<TerminalFeature>of(
                        HangarViews.of(HangarView.MoleState.WORKING, HangarView.PaintOffer.FREE, HangarView.Job.NONE)),
                List.of(),
                new PodChoice(List.of(pod), Optional.of(pod.id())));
        for (int[] size : SIZES) {
            context.setScreen(() -> new HangarPaintScreen(shop));
            HangarPaintScreen paint =
                    context.computeOnClient(client -> ClientSession.screen(client, HangarPaintScreen.class));
            context.runOnClient(client -> paint.resize(size[0], size[1]));
            context.waitTicks(2);
            ClientChecks.requireNone(
                    "the paint shop in debt at " + size[0] + " by " + size[1],
                    context.computeOnClient(client -> readoutCovered(paint)));
        }
    }

    /** A paint row whose tip covers a readout: the status lines, the account line or the debt line. */
    private static Optional<String> readoutCovered(HangarPaintScreen screen) {
        List<AboutTip.Rect> readouts = screen.tipReadouts();
        for (var child : screen.children()) {
            if (child instanceof CrtButton button && button.about().isPresent()) {
                AboutTip.Box box = AboutTip.boxFor(
                        Minecraft.getInstance().font,
                        screen.tipBounds(),
                        screen,
                        button,
                        readouts,
                        Optional.of(screen.tipSpare()));
                Optional<AboutTip.Rect> covered =
                        readouts.stream().filter(box::covers).findFirst();
                if (covered.isPresent()) {
                    return Optional.of("the tip for '" + button.getMessage().getString() + "' covers the readout "
                            + covered.get() + ": " + box);
                }
            }
        }
        return Optional.empty();
    }

    private static TerminalView view(TerminalType type) {
        return new TerminalView(BlockPos.ZERO, type.id(), Optional.empty(), List.of(), PodChoice.NONE);
    }

    /** Each tab's list scrolls, so each row is looked at once it is shown, on both tabs. */
    private static Optional<String> repairProblem(RepairStationScreen screen) {
        AboutTip.Bounds bounds = screen.tipBounds();
        Set<String> seen = new HashSet<>();
        for (RepairStationScreen.Tab tab : RepairStationScreen.Tab.values()) {
            screen.showTab(tab);
            for (int first = 0; first < RepairRows.rowCount(screen); first++) {
                ScreenScroll.scrollTo(screen, first);
                Optional<String> problem = rowsProblem(screen, bounds, screen.tipReadouts(), seen);
                if (problem.isPresent()) {
                    return Optional.of(tab + " scrolled to row " + first + ": " + problem.get());
                }
            }
        }
        return missing(TerminalTypes.REPAIR_STATION, seen, NEEDS_A_POD);
    }

    private static Optional<String> problem(
            Screen screen,
            AboutTip.Bounds bounds,
            List<AboutTip.Rect> readouts,
            TerminalType type,
            Set<String> hidden) {
        Set<String> seen = new HashSet<>();
        Optional<String> problem = rowsProblem(screen, bounds, readouts, seen);
        return problem.isPresent() ? problem : missing(type, seen, hidden);
    }

    /** Every row but CLOSE has a line, the tip shows it by pointer and by focus, and it fits the screen. */
    private static Optional<String> rowsProblem(
            Screen screen, AboutTip.Bounds bounds, List<AboutTip.Rect> readouts, Set<String> seen) {
        Minecraft client = Minecraft.getInstance();
        List<CrtButton> rows = screen.children().stream()
                .filter(CrtButton.class::isInstance)
                .map(CrtButton.class::cast)
                .toList();
        for (CrtButton button : rows) {
            String label = button.getMessage().getString();
            if (label.equals(Component.translatable("screen.deepcharter.terminal.close")
                            .getString())
                    || label.equals(Component.translatable("screen.deepcharter.hangar.paint.back")
                            .getString())) {
                continue;
            }
            if (button.about().isEmpty()) {
                return Optional.of("'" + label + "' says nothing about what it does");
            }
            Component about = button.about().get();
            seen.add(about.getString());
            client.setLastInputType(InputType.KEYBOARD_TAB);
            screen.setFocused(button);
            if (!AboutTip.pointed(screen, -1, -1).equals(Optional.of(button))) {
                return Optional.of("the tip does not show the row the keys moved to: '" + label + "'");
            }
            client.setLastInputType(InputType.MOUSE);
            if (AboutTip.pointed(screen, -1, -1).isPresent()) {
                return Optional.of("the tip stays open on '" + label + "' after a click, with the pointer away");
            }
            screen.setFocused(null);
            if (!AboutTip.pointed(screen, button.getX() + 1, button.getY() + 1).equals(Optional.of(button))) {
                return Optional.of("the tip does not show the pointed-at '" + label + "'");
            }
            AboutTip.Box box = AboutTip.boxFor(client.font, bounds, screen, button, readouts, Optional.empty());
            if (box.lines().size() > AboutTip.MAX_LINES) {
                return Optional.of(
                        "the line for '" + label + "' wraps to " + box.lines().size() + " rows, over the "
                                + AboutTip.MAX_LINES + " the tip has: " + about.getString());
            }
            if (!AboutTip.inside(box, AboutTip.allowed(client.font, bounds))) {
                return Optional.of("the tip for '" + label + "' leaves the content area " + bounds + ": " + box);
            }
            if (box.covers(AboutTip.Rect.of(button))) {
                return Optional.of("the tip for '" + label + "' covers the row it belongs to: " + box);
            }
            for (CrtButton other : rows) {
                if (other != button
                        && other.about().isPresent()
                        && other.visible
                        && box.covers(AboutTip.Rect.of(other))) {
                    return Optional.of("the tip for '" + label + "' covers the row '"
                            + other.getMessage().getString() + "': " + box);
                }
            }
            // The title, its rule and the intro are covered whole or not at all, halo and rule ends included: a box
            // edge across one leaves a sliver of it showing.
            AboutTip.Rect title = AboutTip.titleArea(client.font, bounds);
            if (!box.coversWholeOrNone(title)) {
                return Optional.of("the tip for '" + label + "' covers the title " + title + " in part: " + box);
            }
            AboutTip.Rect intro = AboutTip.introArea(bounds);
            if (!box.coversWholeOrNone(intro)) {
                return Optional.of("the tip for '" + label + "' covers the intro " + intro + " in part: " + box);
            }
            for (AboutTip.Rect readout : readouts) {
                if (box.covers(readout)) {
                    return Optional.of("the tip for '" + label + "' covers a readout " + readout + ": " + box);
                }
            }
        }
        if (AboutTip.pointed(screen, -1, -1).isPresent()) {
            return Optional.of("the tip shows a line with nothing pointed at");
        }
        return Optional.empty();
    }

    /** The rows between them showed every line the terminal's wares hold, bar those that need a pod. */
    private static Optional<String> missing(TerminalType type, Set<String> seen, Set<String> skipped) {
        Set<String> absent = TerminalWares.of(type).stream()
                .filter(ware -> !skipped.contains(ware.id()))
                .map(ware -> ware.line().getString())
                .filter(line -> !seen.contains(line))
                .collect(Collectors.toSet());
        return absent.isEmpty() ? Optional.empty() : Optional.of("no row showed " + absent);
    }
}
