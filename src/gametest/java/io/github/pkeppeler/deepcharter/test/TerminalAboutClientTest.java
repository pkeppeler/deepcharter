package io.github.pkeppeler.deepcharter.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarPaintScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.FuseSale;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.HangarViews;
import io.github.pkeppeler.deepcharter.test.support.RepairRows;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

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
    private static final Pattern OFFERED_ROW = Pattern.compile("^(BUY |T\\d |TIER \\d )");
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
                checkNeedsPower(context, size, at);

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
            // A charter with an empty account, which every tier row is short for; the paint shop then borrows.
            foundCharter(context, world);
            for (int[] size : SIZES) {
                checkTierTooltips(context, size);
                checkNeedsPowerUnderTooltips(context, size);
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
        UpgradeScreen screen = openUpgrade(context, size, slots);
        Set<String> seen = new HashSet<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            chooseTrack(context, screen, track, 0);
            ClientChecks.requireNone(
                    "the upgrade terminal, " + track.id() + at,
                    context.computeOnClient(client -> upgradeProblem(screen, track, seen)));
            checkFocusKept(context, screen, track, at);
        }
        Set<String> fuses = Stream.of(Building.values()).map(FuseSale::ware).collect(Collectors.toSet());
        ClientChecks.requireNone(
                "the upgrade terminal" + at,
                context.computeOnClient(client -> missing(TerminalTypes.UPGRADE_TERMINAL, seen, fuses)));
    }

    /**
     * The line that names the building a part needs stands over the tier rows, where no row's tooltip and no tip lies
     * on it (#2630).
     */
    private static void checkNeedsPower(ClientGameTestContext context, int[] size, String at) {
        List<UpgradeView.Slot> slots = Stream.of(ComponentTrack.values())
                .map(track -> new UpgradeView.Slot(track, 0, 0))
                .toList();
        UpgradeScreen screen =
                openUpgrade(context, size, slots, List.of(new UpgradeView.Fuse(Building.BRICKWORKS.id(), true)));
        for (ComponentTrack track : List.of(
                ComponentTrack.SPOIL_HOPPER,
                ComponentTrack.BRICK_RACK,
                ComponentTrack.LINER,
                ComponentTrack.HEAT_SHIELD)) {
            chooseTrack(context, screen, track, 0);
            ClientChecks.requireNone(
                    "the brickworks line of " + track.id() + at,
                    context.computeOnClient(client -> needsPowerProblem(screen)));
        }
        for (ComponentTrack track : List.of(ComponentTrack.BRICK_RACK, ComponentTrack.BRICK_PRESS)) {
            chooseTrack(context, screen, track, 0);
            ClientChecks.requireNone(
                    "the spoil hopper line of " + track.id() + at,
                    context.computeOnClient(client -> hopperNeedProblem(screen)));
        }
        // #2508: a pod that has the hopper is not told to get one.
        UpgradeScreen met = openUpgrade(
                context,
                size,
                Stream.of(ComponentTrack.values())
                        .map(track -> new UpgradeView.Slot(
                                track,
                                track == ComponentTrack.SPOIL_HOPPER ? 1 : 0,
                                track == ComponentTrack.SPOIL_HOPPER ? 1 : 0))
                        .toList());
        chooseTrack(context, met, ComponentTrack.BRICK_PRESS, 0);
        ClientChecks.requireNone(
                "the brick press's page with a hopper fitted" + at,
                context.computeOnClient(client -> DrawnText.of(met).stream()
                        .map(DrawnText.Drawn::text)
                        .filter(text -> text.contains("NEEDS A SPOIL HOPPER"))
                        .findFirst()));
    }

    /**
     * The same line with a charter that has no money, so each tier row for sale carries vanilla's tooltip, and one
     * over a tier already held (#2770): no tooltip lies on the line, wherever on a row the pointer rests or with the
     * keys.
     */
    private static void checkNeedsPowerUnderTooltips(ClientGameTestContext context, int[] size) {
        String at = " at " + size[0] + " by " + size[1];
        stillOfTheLineUnderATooltip(context, size);
        for (int held : new int[] {0, 1}) {
            List<UpgradeView.Slot> slots = Stream.of(ComponentTrack.values())
                    .map(track -> new UpgradeView.Slot(track, held, held))
                    .toList();
            UpgradeScreen screen =
                    openUpgrade(context, size, slots, List.of(new UpgradeView.Fuse(Building.BRICKWORKS.id(), true)));
            for (ComponentTrack track : List.of(
                    ComponentTrack.SPOIL_HOPPER,
                    ComponentTrack.BRICK_RACK,
                    ComponentTrack.LINER,
                    ComponentTrack.HEAT_SHIELD)) {
                if (held < track.maxTier()) {
                    chooseTrack(context, screen, track, held);
                    ClientChecks.requireNone(
                            "the brickworks line of " + track.id() + " over tier " + held + at,
                            context.computeOnClient(client -> lineUnderTooltip(screen)));
                }
            }
        }
    }

    /** A still with the pointer on the first tier row, in a window whose GUI is {@code size}. */
    private static void stillOfTheLineUnderATooltip(ClientGameTestContext context, int[] size) {
        context.getInput().resizeWindow(size[0] * 2, size[1] * 2);
        context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
        List<UpgradeView.Slot> slots = Stream.of(ComponentTrack.values())
                .map(track -> new UpgradeView.Slot(track, 0, 0))
                .toList();
        UpgradeScreen screen =
                openUpgrade(context, size, slots, List.of(new UpgradeView.Fuse(Building.BRICKWORKS.id(), true)));
        chooseTrack(context, screen, ComponentTrack.LINER, 0);
        int[] row = context.computeOnClient(client -> {
            CrtButton first = tierRows(screen).getFirst();
            return new int[] {first.getX() + first.getWidth() / 2, first.getY() + first.getHeight() / 2};
        });
        ClientCursor.moveTo(context, row[0], row[1]);
        context.waitTicks(3); // tick-wait: vanilla shows a tooltip from the frame after the pointer rests
        context.takeScreenshot("upgrade-power-line-" + size[0]);
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
    }

    private static Optional<String> lineUnderTooltip(UpgradeScreen screen) {
        Minecraft client = Minecraft.getInstance();
        DrawnText.Drawn line = DrawnText.of(screen).stream()
                .filter(text -> text.text().startsWith("NEEDS THE"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no line says the part needs the brickworks"));
        AboutTip.Rect readout = new AboutTip.Rect(
                line.box().x(), line.box().y(), line.box().width(), line.box().height());
        List<String> plain =
                DrawnText.of(screen).stream().map(DrawnText.Drawn::text).toList();
        int tooltips = 0;
        List<CrtButton> tiers = offeredRows(screen);
        if (tiers.isEmpty()) {
            return Optional.of("no tier row");
        }
        for (CrtButton row : tiers) {
            AboutTip.Box tip = AboutTip.boxFor(
                    client.font, screen.tipBounds(), screen, row, screen.tipReadouts(), Optional.empty());
            List<List<DrawnText.Drawn>> frames = new ArrayList<>();
            client.setLastInputType(InputType.MOUSE);
            for (int x : new int[] {row.getX() + 1, row.getX() + row.getWidth() / 2, row.getRight() - 1}) {
                for (int y : new int[] {row.getY(), row.getBottom() - 1}) {
                    frames.add(withTooltip(screen, x, y));
                }
            }
            client.setLastInputType(InputType.KEYBOARD_TAB);
            screen.setFocused(row);
            frames.add(withTooltip(screen, -1, -1));
            screen.setFocused(null);
            client.setLastInputType(InputType.MOUSE);
            for (List<DrawnText.Drawn> frame : frames) {
                List<DrawnText.Drawn> tooltip = tooltipLines(frame, plain, tip);
                tooltips += tooltip.size();
                Optional<DrawnText.Drawn> over = tooltip.stream()
                        .filter(text -> tooltipBackground(text).overlaps(readout))
                        .findFirst();
                if (over.isPresent()) {
                    return Optional.of("the tooltip '" + over.get().text() + "' at "
                            + over.get().box() + " lies on the line at " + line.box() + ", row at y " + row.getY());
                }
            }
        }
        return tooltips == 0 ? Optional.of("no tier row showed a tooltip") : Optional.empty();
    }

    private static Optional<String> needsPowerProblem(UpgradeScreen screen) {
        DrawnText.Drawn line = DrawnText.of(screen).stream()
                .filter(text -> text.text().startsWith("NEEDS THE"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no line says the part needs the brickworks"));
        List<CrtButton> tiers = tierRows(screen);
        if (tiers.isEmpty()) {
            return Optional.of("no tier row");
        }
        AboutTip.Rect readout = new AboutTip.Rect(
                line.box().x(), line.box().y(), line.box().width(), line.box().height());
        List<String> plain =
                DrawnText.of(screen).stream().map(DrawnText.Drawn::text).toList();
        for (CrtButton row : tiers) {
            if (line.box().y() + line.box().height() > row.getY()) {
                return Optional.of("the line at " + line.box() + " is not over the row at y " + row.getY());
            }
            AboutTip.Box tip = AboutTip.boxFor(
                    Minecraft.getInstance().font,
                    screen.tipBounds(),
                    screen,
                    row,
                    screen.tipReadouts(),
                    Optional.empty());
            if (tip.covers(readout)) {
                return Optional.of("the tip " + tip + " covers the line at " + line.box());
            }
            List<DrawnText.Drawn> hovered =
                    withTooltip(screen, row.getX() + row.getWidth() / 2, row.getY() + row.getHeight() / 2);
            Optional<DrawnText.Drawn> over = tooltipLines(hovered, plain, tip).stream()
                    .filter(text -> tooltipBackground(text).overlaps(readout))
                    .findFirst();
            if (over.isPresent()) {
                return Optional.of("the tooltip '" + over.get().text() + "' lies on the line at " + line.box());
            }
        }
        return Optional.empty();
    }

    /** The line that a part needs a spoil hopper stands over the tier rows too (#2630). */
    private static Optional<String> hopperNeedProblem(UpgradeScreen screen) {
        DrawnText.Drawn line = DrawnText.of(screen).stream()
                .filter(text -> text.text().contains("NEEDS A SPOIL HOPPER"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no line says that it needs a spoil hopper"));
        return tierRows(screen).stream()
                .filter(row -> line.box().y() + line.box().height() > row.getY())
                .findFirst()
                .map(row -> "the line at " + line.box() + " is not over the row at y " + row.getY());
    }

    private static UpgradeScreen openUpgrade(ClientGameTestContext context, int[] size, List<UpgradeView.Slot> slots) {
        return openUpgrade(context, size, slots, List.of());
    }

    private static UpgradeScreen openUpgrade(
            ClientGameTestContext context, int[] size, List<UpgradeView.Slot> slots, List<UpgradeView.Fuse> fuses) {
        TerminalView terminal = new TerminalView(
                BlockPos.ZERO,
                TerminalTypes.UPGRADE_TERMINAL.id(),
                Optional.<TerminalFeature>of(new UpgradeView(
                        Optional.of(
                                new UpgradeView.Pod("PROSPECTOR-9999", Chassis.PROSPECTOR.id(), 3, false, true, slots)),
                        false,
                        fuses)),
                List.of(),
                PodChoice.NONE);
        context.setScreen(() -> new UpgradeScreen(terminal));
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        context.runOnClient(client -> screen.resize(size[0], size[1]));
        return screen;
    }

    private static void chooseTrack(
            ClientGameTestContext context, UpgradeScreen screen, ComponentTrack track, int held) {
        context.runOnClient(client -> UpgradeShown.reveal(screen, track));
        context.clickScreenButton(trackName(context, track) + "  T" + held);
    }

    private static String trackName(ClientGameTestContext context, ComponentTrack track) {
        return context.computeOnClient(client -> Component.translatable("deepcharter.upgrade.track." + track.id())
                .getString());
    }

    /** Enter on a track's row rebuilds the page: the focus, and so the row's tip, stays on that row. */
    private static void checkFocusKept(
            ClientGameTestContext context, UpgradeScreen screen, ComponentTrack track, String at) {
        String label = trackName(context, track) + "  T0";
        context.runOnClient(client -> {
            // As after Tab: Enter alone does not say the player is on the keys.
            client.setLastInputType(InputType.KEYBOARD_TAB);
            screen.setFocused(ClientChecks.buttons(screen).stream()
                    .filter(button -> button.getMessage().getString().endsWith(label))
                    .findFirst()
                    .orElseThrow());
        });
        context.getInput().pressKey(InputConstants.KEY_RETURN);
        context.waitTicks(1); // tick-wait: the key reaches the screen
        ClientChecks.requireNone(
                "Enter on " + track.id() + at,
                context.computeOnClient(client -> AboutTip.pointed(screen, -1, -1)
                                .filter(row -> row.getMessage().getString().endsWith(label))
                                .isPresent()
                        ? Optional.<String>empty()
                        : Optional.of("the focus, and the tip with it, left the row: " + screen.getFocused())));
        context.runOnClient(client -> {
            screen.setFocused(null);
            client.setLastInputType(InputType.MOUSE);
        });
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
        List<String> drawn =
                DrawnText.of(screen).stream().map(DrawnText.Drawn::text).toList();
        String first = line.substring(0, Math.min(20, line.length()));
        if (drawn.stream().anyMatch(text -> text.startsWith(first))) {
            return Optional.of("the page still draws the line '" + first + "' with no row pointed at");
        }
        return rowsProblem(screen, screen.tipBounds(), screen.tipReadouts(), seen);
    }

    private static void foundCharter(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            UUID player = server.getPlayerList().getPlayers().getFirst().getUUID();
            ClientChecks.require(Charters.found(server, player, "Paint Debtors").isEmpty(), "founding should succeed");
        });
        ClientWait.until(
                context,
                "the charter on the client",
                client -> ClientCharter.view().isPresent(),
                client -> "charter " + ClientCharter.view());
    }

    /**
     * A tier row the account is short for carries a vanilla tooltip, and one over a fitted part a trade-in's too.
     * Neither may lie on the tip, by pointer or by keys. Each track here has one tier row, with nothing under it.
     */
    private static void checkTierTooltips(ClientGameTestContext context, int[] size) {
        List<UpgradeView.Slot> slots = Stream.of(ComponentTrack.values())
                .map(track -> new UpgradeView.Slot(track, track == ComponentTrack.LINER ? 1 : 0, 0))
                .toList();
        UpgradeScreen screen = openUpgrade(context, size, slots);
        for (ComponentTrack track : List.of(ComponentTrack.SPOIL_HOPPER, ComponentTrack.BRACE, ComponentTrack.LINER)) {
            chooseTrack(context, screen, track, track == ComponentTrack.LINER ? 1 : 0);
            ClientChecks.requireNone(
                    "the upgrade terminal's tooltips, " + track.id() + " at " + size[0] + " by " + size[1],
                    context.computeOnClient(client -> tooltipOnTip(screen)));
        }
    }

    /**
     * Every row of the tier column, however it is worded: "BUY TIER 1 ...", or over a tier held "T2 $... " and
     * "TIER 3 ...". A track's row starts with its name.
     */
    private static List<CrtButton> offeredRows(UpgradeScreen screen) {
        return ClientChecks.buttons(screen).stream()
                .filter(button ->
                        OFFERED_ROW.matcher(button.getMessage().getString()).find())
                .map(CrtButton.class::cast)
                .toList();
    }

    private static List<CrtButton> tierRows(UpgradeScreen screen) {
        String buy = Component.translatable("screen.deepcharter.upgrade.buy", "", "", "")
                .getString()
                .substring(0, 3);
        return ClientChecks.buttons(screen).stream()
                .filter(button -> button.getMessage().getString().startsWith(buy))
                .map(CrtButton.class::cast)
                .toList();
    }

    private static Optional<String> tooltipOnTip(UpgradeScreen screen) {
        Minecraft client = Minecraft.getInstance();
        List<CrtButton> tiers = tierRows(screen);
        if (tiers.size() != 1) {
            return Optional.of("expected one tier row, got " + tiers.size());
        }
        CrtButton row = tiers.getFirst();
        AboutTip.Box box =
                AboutTip.boxFor(client.font, screen.tipBounds(), screen, row, screen.tipReadouts(), Optional.empty());
        List<String> plain =
                DrawnText.of(screen).stream().map(DrawnText.Drawn::text).toList();
        for (int x : new int[] {row.getX() + 1, row.getX() + row.getWidth() / 2, row.getRight() - 1}) {
            for (int y : new int[] {row.getY(), row.getBottom() - 1}) {
                client.setLastInputType(InputType.MOUSE);
                Optional<String> problem = tooltipProblem(withTooltip(screen, x, y), plain, box, row);
                if (problem.isPresent()) {
                    return Optional.of("pointer at " + x + "," + y + ": " + problem.get());
                }
            }
        }
        client.setLastInputType(InputType.KEYBOARD_TAB);
        screen.setFocused(row);
        Optional<String> problem = tooltipProblem(withTooltip(screen, -1, -1), plain, box, row);
        screen.setFocused(null);
        client.setLastInputType(InputType.MOUSE);
        return problem.map(found -> "by the keys: " + found);
    }

    /** The frame at the pointer once vanilla shows the tooltip: it draws none in the first hovered millisecond. */
    private static List<DrawnText.Drawn> withTooltip(UpgradeScreen screen, int x, int y) {
        DrawnText.of(screen, x, y);
        long start = Util.getMillis();
        while (Util.getMillis() <= start) {
            Thread.onSpinWait();
        }
        return DrawnText.of(screen, x, y);
    }

    /** What the row's tooltip drew: the text new against {@code plain} that is not the tip's. */
    private static Optional<String> tooltipProblem(
            List<DrawnText.Drawn> drawn, List<String> plain, AboutTip.Box box, CrtButton row) {
        List<DrawnText.Drawn> tooltip = tooltipLines(drawn, plain, box);
        if (tooltip.isEmpty()) {
            return Optional.of("no tooltip drawn for '" + row.getMessage().getString() + "': " + drawn);
        }
        return tooltip.stream()
                .filter(text -> box.covers(tooltipBackground(text)))
                .findFirst()
                .map(text -> "the tooltip '" + text.text() + "' at " + text.box() + " lies on the tip " + box);
    }

    /** The text of {@code drawn} that is new against {@code plain} and is not the tip's: a tooltip's. */
    private static List<DrawnText.Drawn> tooltipLines(
            List<DrawnText.Drawn> drawn, List<String> plain, AboutTip.Box tip) {
        return drawn.stream()
                .filter(text -> !plain.contains(text.text()) && !tip.lines().contains(text.text()))
                .toList();
    }

    /** Vanilla's tooltip background under a line of its text. */
    private static AboutTip.Rect tooltipBackground(DrawnText.Drawn text) {
        // It reaches this far past the text.
        int frame = 4;
        return new AboutTip.Rect(
                text.box().x() - frame,
                text.box().y() - frame,
                text.box().width() + 2 * frame,
                text.box().height() + 2 * frame);
    }

    /**
     * The paint shop of a charter in debt (#2196): it draws the debt under the account, and a paint's tip must cover no
     * readout.
     */
    private static void checkPaintShopInDebt(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            UUID player = server.getPlayerList().getPlayers().getFirst().getUUID();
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
