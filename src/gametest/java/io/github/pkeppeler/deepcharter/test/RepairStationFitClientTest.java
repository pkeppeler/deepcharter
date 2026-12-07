package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PartAxis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RepairRows;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Client GameTest for #268: the repair station fits the screen at the GUI size of an 854 by 480 window (about 427 by
 * 240) and at 320 by 240, the smallest GUI. The account is the longest the screen can show, and the hull line is both
 * the one with a pod and the one without. On each tab (#1617), at every scroll position, each button, text line and the
 * scroll bar, the typed-out intro included, is inside the screen and clear of the others, and between them the
 * positions show every row of that tab's list. The pod is limp with a four-digit service, so both soot rows (#1280)
 * show at their widest and must clear their buttons' edges.
 *
 * <p>A tab's list draws its bar (#1616) exactly when it holds more rows than it shows. With no pod the REPAIRS rows say
 * so and cannot be pressed, while SUPPLIES still sells; and the station reopens on the tab the player last looked at.
 */
public class RepairStationFitClientTest implements FabricClientGameTest {
    private static final String LAST_ROW = "BUY MATTER TRANSMITTER $1,650";
    /** Soot whose full service costs four digits: the widest the paid row gets. */
    private static final float SOOT = 113f;

    private static final List<String> SOOT_ROWS = List.of("SERVICE ALL 113 L ($1,130)", "SCRAPE FLUE (FREE, SLOW)");

    /** The REPAIRS rows with no pod parked: they name what is missing instead of a price. */
    private static final List<String> NO_POD_ROWS = List.of("REPAIR 10 HP: PARK POD", "REPAIR ALL: PARK POD");

    /** A SUPPLIES row, which sells to the pack with or without a pod (#1617). */
    private static final String SOLD_WITHOUT_A_POD = "BUY DYNAMITE $120";

    private static final List<String> TAB_LABELS = List.of("REPAIRS", "SUPPLIES");

    /**
     * Every other label a soot row can take, at its widest: a part service and a countdown of four digits each, and
     * the row of an account short of a litre. The list cannot be put in those states with the account above, so their
     * labels are measured against the service row's button.
     */
    private static final List<Component> OTHER_SOOT_LABELS = List.of(
            Component.translatable("screen.deepcharter.repair.service_part", 103, 113, Money.format(1030)),
            Component.translatable("screen.deepcharter.repair.service_unpaid", Money.format(1000)),
            Component.translatable("screen.deepcharter.repair.scraping", 1000));

    private static final long LONGEST_DEPOSIT = 9_999_999_999_999L;
    private static final int FAR = 1000;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.runOnClient(client -> expectNanobotLinesNameTheirFigures());
            RepairStationClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(RepairStationClientTest::setUp);
            singleplayer.getServer().runOnServer(server -> {
                require(
                        Charters.deposit(server, scene.charter().id(), LONGEST_DEPOSIT)
                                .isEmpty(),
                        "funding should succeed");
                // Limp, so both soot rows show, and enough soot for a four-digit service.
                scene.pod()
                        .setAttached(
                                EngineSoot.STATE, Versioned.of(new EngineSoot.State(SOOT, 0f, 0f, Optional.empty())));
            });
            ClientWait.until(
                    context,
                    "the soot on the client",
                    client -> client.level != null
                            && client.level.getEntity(scene.pod().getId()) instanceof PodEntity pod
                            && EngineSoot.soot(pod) == SOOT);
            ClientWait.until(
                    context,
                    "the account above the longest deposit",
                    client -> ClientCharter.view()
                            .map(charter -> charter.balance() > LONGEST_DEPOSIT)
                            .orElse(false),
                    client -> "charter " + ClientCharter.view());
            BlockPos farAway = scene.station().offset(FAR, 0, FAR);
            boolean sawBar = false;
            boolean sawNoBar = false;
            // Both hull lines: the pod parked at the station, and no pod.
            for (BlockPos at : List.of(scene.station(), farAway)) {
                TerminalView view = new TerminalView(
                        at, TerminalTypes.REPAIR_STATION.id(), Optional.empty(), List.of(), PodChoice.NONE);
                // A size and the fewest rows it must show: a smaller list is a layout that wastes the screen.
                for (int[] size : new int[][] {{427, 240, 4}, {320, 240, 3}}) {
                    context.setScreen(() -> new RepairStationScreen(view));
                    RepairStationScreen screen =
                            context.computeOnClient(client -> ClientSession.screen(client, RepairStationScreen.class));
                    context.runOnClient(client -> screen.resize(size[0], size[1]));
                    for (RepairStationScreen.Tab tab : RepairStationScreen.Tab.values()) {
                        String when = "at " + size[0] + " by " + size[1] + " on " + tab
                                + (at == farAway ? " without a pod" : " with a pod");
                        context.runOnClient(client -> screen.showTab(tab));
                        ClientChecks.requireNone(
                                when, context.computeOnClient(client -> problem(screen, size[2], at != farAway)));
                        boolean scrolls =
                                context.computeOnClient(client -> RepairRows.rowCount(screen) > screen.visibleRows());
                        sawBar |= scrolls;
                        sawNoBar |= !scrolls;
                    }
                }
            }
            require(
                    sawBar && sawNoBar,
                    "the checks should meet a list that scrolls and one that fits, to see the bar shown and not");
            rememberedTab(context, scene.station());
            context.setScreen(() -> null);
        }
    }

    /** Opening the station again shows the tab the player last chose, and each tab keeps its own scroll. */
    private static void rememberedTab(ClientGameTestContext context, BlockPos station) {
        TerminalView view = new TerminalView(
                station, TerminalTypes.REPAIR_STATION.id(), Optional.empty(), List.of(), PodChoice.NONE);
        context.runOnClient(client ->
                ClientSession.screen(client, RepairStationScreen.class).showTab(RepairStationScreen.Tab.SUPPLIES));
        context.setScreen(() -> new RepairStationScreen(view));
        RepairStationScreen reopened =
                context.computeOnClient(client -> ClientSession.screen(client, RepairStationScreen.class));
        require(
                context.computeOnClient(client -> RepairRows.tab(reopened)) == RepairStationScreen.Tab.SUPPLIES,
                "the station reopens on SUPPLIES, the tab last shown");
        context.runOnClient(client -> {
            reopened.resize(320, 240);
            ScreenScroll.scrollTo(reopened, 2);
            reopened.showTab(RepairStationScreen.Tab.REPAIRS);
            reopened.showTab(RepairStationScreen.Tab.SUPPLIES);
        });
        require(
                context.computeOnClient(client -> ScreenScroll.first(reopened)) == 2,
                "SUPPLIES keeps its scroll across a look at REPAIRS");
        context.runOnClient(client -> reopened.showTab(RepairStationScreen.Tab.REPAIRS));
    }

    private static Optional<String> problem(RepairStationScreen screen, int fewestRows, boolean withPod) {
        if (screen.visibleRows() < fewestRows) {
            return Optional.of("the list shows " + screen.visibleRows() + " rows, fewer than " + fewestRows);
        }
        boolean scrolls = RepairRows.rowCount(screen) > screen.visibleRows();
        if (scrolls != screen.getNarrationMessage().getString().contains("OF " + RepairRows.rowCount(screen))) {
            return Optional.of("the narration should say which rows are shown exactly while the list scrolls: "
                    + screen.getNarrationMessage().getString());
        }
        if (!screen.getNarrationMessage()
                .getString()
                .contains(RepairRows.tab(screen).name() + " tab")) {
            return Optional.of("the narration does not name the tab: "
                    + screen.getNarrationMessage().getString());
        }
        ScreenScroll.scrollTo(screen, 0);
        if (scrolls != screen.scrollBar().isPresent()) {
            return Optional.of(RepairRows.rowCount(screen) + " rows in a list showing " + screen.visibleRows()
                    + (scrolls ? " but no" : " and a") + " scroll bar");
        }
        Set<String> seen = new HashSet<>();
        ScreenScroll.scrollTo(screen, 0);
        for (int first = 0; first < RepairRows.rowCount(screen); first++) {
            ScreenScroll.scrollTo(screen, first);
            Optional<String> problem = stepProblem(screen, seen);
            if (problem.isPresent()) {
                return Optional.of("scrolled to row " + RepairRows.firstRow(screen) + ": " + problem.get());
            }
        }
        boolean supplies = RepairRows.tab(screen) == RepairStationScreen.Tab.SUPPLIES;
        if (supplies && !seen.contains(LAST_ROW)) {
            return Optional.of("SUPPLIES never shows '" + LAST_ROW + "'");
        }
        if (!supplies && withPod && !seen.containsAll(SOOT_ROWS)) {
            return Optional.of("REPAIRS never shows the soot rows " + SOOT_ROWS + ", it shows " + seen);
        }
        if (!supplies && !withPod && !seen.containsAll(NO_POD_ROWS)) {
            return Optional.of("REPAIRS without a pod should show " + NO_POD_ROWS + ", it shows " + seen);
        }
        // The rows, the two tabs and CLOSE.
        if (seen.size() != RepairRows.rowCount(screen) + 3) {
            return Optional.of("the list shows " + (seen.size() - 3) + " rows of " + RepairRows.rowCount(screen));
        }
        Optional<String> pressable = pressableProblem(screen, withPod);
        if (pressable.isPresent()) {
            return pressable;
        }
        return scrolls ? keyProblem(screen) : Optional.empty();
    }

    /**
     * Without a pod the REPAIRS rows cannot be pressed (the server would refuse them), and SUPPLIES sells all the same.
     */
    private static Optional<String> pressableProblem(RepairStationScreen screen, boolean withPod) {
        for (int first = 0; first < RepairRows.rowCount(screen); first++) {
            ScreenScroll.scrollTo(screen, first);
            for (Button row : rows(screen)) {
                String label = row.getMessage().getString();
                if (!withPod && RepairRows.tab(screen) == RepairStationScreen.Tab.REPAIRS && row.active) {
                    return Optional.of("'" + label + "' can be pressed with no pod parked");
                }
                if (label.equals(SOLD_WITHOUT_A_POD) && !row.active) {
                    return Optional.of("'" + label + "' cannot be pressed" + (withPod ? "" : " with no pod parked"));
                }
            }
        }
        return Optional.empty();
    }

    /** The list's rows as shown: the buttons less the two tabs and CLOSE. */
    private static List<Button> rows(RepairStationScreen screen) {
        Set<String> notRows = new HashSet<>(TAB_LABELS);
        notRows.add(Component.translatable("screen.deepcharter.terminal.close").getString());
        return ClientChecks.buttons(screen).stream()
                .filter(button -> !notRows.contains(button.getMessage().getString()))
                .toList();
    }

    /** Down from the last shown row scrolls one row and focuses the row that came into view; Up from the first row goes back. */
    private static Optional<String> keyProblem(RepairStationScreen screen) {
        ScreenScroll.scrollTo(screen, 0);
        List<Button> buttons = rows(screen);
        Button last = buttons.get(screen.visibleRows() - 1);
        screen.setFocused(last);
        screen.keyPressed(new KeyEvent(InputConstants.KEY_DOWN, 0, 0));
        if (RepairRows.firstRow(screen) != 1
                || !(screen.getFocused() instanceof Button now)
                || now.getY() != last.getY()) {
            return Optional.of("Down from the last row did not scroll one row and focus the row that came into view");
        }
        Button first = rows(screen).getFirst();
        screen.setFocused(first);
        screen.keyPressed(new KeyEvent(InputConstants.KEY_TAB, 0, InputConstants.MOD_SHIFT));
        if (RepairRows.firstRow(screen) != 0
                || !(screen.getFocused() instanceof Button back)
                || back.getY() != first.getY()) {
            return Optional.of("Shift+Tab from the first row did not scroll back one row and focus it");
        }
        return Optional.empty();
    }

    /**
     * A soot row's label clears both edges of its button by the panel's margin, in the game's font and in the terminal
     * font after the panel's pip (#1280: the four-digit service touched the edge).
     */
    private static Optional<String> sootLabelCrowded(Button button) {
        List<String> labels = new ArrayList<>(List.of(button.getMessage().getString()));
        OTHER_SOOT_LABELS.forEach(other -> labels.add(other.getString()));
        Font font = Minecraft.getInstance().font;
        for (String label : labels) {
            int plain = font.width(label) + 2 * PanelLook.LABEL_MARGIN;
            int terminal = CrtText.width(font, label);
            int panelEnd = PanelLook.current().labelStart(button.getWidth(), terminal, true)
                    + terminal
                    + PanelLook.LABEL_MARGIN;
            if (plain > button.getWidth() || panelEnd > button.getWidth()) {
                return Optional.of("'" + label + "' needs " + Math.max(plain, panelEnd)
                        + " px with its margins in a button " + button.getWidth() + " wide");
            }
        }
        return Optional.empty();
    }

    /**
     * Every button, text line and the scroll bar lies inside the screen, a button holds its whole label, and nothing
     * overlaps.
     */
    private static Optional<String> stepProblem(RepairStationScreen screen, Set<String> seen) {
        List<Button> buttons = ClientChecks.buttons(screen);
        List<RepairStationScreen.TextLine> lines = new ArrayList<>(screen.introLines());
        lines.addAll(screen.textLines());
        Optional<ScrollList.Bar> bar = screen.scrollBar();
        if (bar.isPresent()) {
            ClientChecks.Box box = new ClientChecks.Box(
                    bar.get().left(),
                    bar.get().top(),
                    bar.get().right() - bar.get().left(),
                    bar.get().bottom() - bar.get().top());
            Optional<String> problem = ClientChecks.boxLeavesScreen(screen, "the scroll bar", box);
            for (Button button : buttons) {
                if (problem.isEmpty() && ClientChecks.overlaps(box, ClientChecks.Box.of(button))) {
                    problem = Optional.of("the scroll bar " + box + " overlaps " + ClientChecks.labelOf(button));
                }
            }
            for (RepairStationScreen.TextLine line : lines) {
                if (problem.isEmpty()
                        && ClientChecks.overlaps(box, ClientChecks.Box.ofText(line.x(), line.y(), line.text()))) {
                    problem = Optional.of("the scroll bar " + box + " overlaps the line '" + line.text() + "'");
                }
            }
            if (problem.isPresent()) {
                return problem;
            }
        }
        for (Button button : buttons) {
            String label = button.getMessage().getString();
            seen.add(label);
            Optional<String> problem = ClientChecks.buttonLeavesScreen(screen, button)
                    .or(() -> ClientChecks.labelClipped(button))
                    .or(() -> SOOT_ROWS.contains(label) ? sootLabelCrowded(button) : Optional.empty())
                    .or(() -> ClientChecks.widgetOverlaps(button, buttons));
            if (problem.isPresent()) {
                return problem;
            }
        }
        for (RepairStationScreen.TextLine line : lines) {
            ClientChecks.Box box = ClientChecks.Box.ofText(line.x(), line.y(), line.text());
            Optional<String> problem = ClientChecks.textLeavesScreen(
                            screen, "the line", line.x(), line.y(), line.text())
                    .or(() -> line.y() < screen.listTop() && box.bottom() > screen.listTop()
                            ? Optional.of("the line '" + line.text() + "' ends at " + box.bottom()
                                    + ", past where the list starts at " + screen.listTop())
                            : Optional.empty())
                    .or(() -> ClientChecks.textUnderButton("the line", line.x(), line.y(), line.text(), buttons));
            if (problem.isPresent()) {
                return problem;
            }
            for (RepairStationScreen.TextLine other : lines) {
                if (other != line
                        && ClientChecks.overlaps(box, ClientChecks.Box.ofText(other.x(), other.y(), other.text()))) {
                    return Optional.of("the line '" + line.text() + "' overlaps '" + other.text() + "'");
                }
            }
        }
        return Optional.empty();
    }

    /**
     * The nanobot tiers' spec lines (#1671) quote figures, MK 2 its hull and MK 3 its gain on a stock and on a Mole's
     * best hull, so a retune of the tuning or the hull ladder must change them: they read the figures it gives.
     */
    private static void expectNanobotLinesNameTheirFigures() {
        RepairTuning tuning = RepairTuning.DEFAULT;
        String mk2 = Component.translatable("deepcharter.spec.item.hull_nanobots_mk2")
                .getString();
        String mk3 = Component.translatable("deepcharter.spec.item.hull_nanobots_mk3")
                .getString();
        int stock = Math.round(tuning.nanobotMk3Share() * PodStats.base().maxHull());
        int best = Math.round(tuning.nanobotMk3Share()
                * PodComponents.axisAt(ComponentTrack.HULL, PartAxis.MAX_HULL, Chassis.MOLE.tierCap()));
        require(
                mk2.contains("+" + Math.round(tuning.nanobotMk2Hp()) + " ")
                        && mk3.contains(stock + " HP stock")
                        && mk3.contains(best + " on a Mole's best"),
                "the nanobot lines quote MK 2's " + tuning.nanobotMk2Hp() + " and MK 3's " + stock + " and " + best
                        + ": '" + mk2 + "', '" + mk3 + "'");
    }
}
