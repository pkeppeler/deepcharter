package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractState;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.client.outpost.IncidentReportScreen;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.IncidentReportPayload;
import io.github.pkeppeler.deepcharter.outpost.VisitCause;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.ScreenLayoutClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ContractShown;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * The texts the lang-fit gate made shorter or cut to their room (#2167), each on its panel at the narrowest GUI (320 x
 * 240) and with the longest names and figures the game gives it.
 */
public class LangFitScenario extends EvidenceScenario {
    private static final int WINDOW_WIDTH = 1280;
    private static final int WINDOW_HEIGHT = 960;
    private static final int GUI_SCALE = 4;
    private static final int TOOLTIP_DOWN = 60;

    /** More ticks than the longest report takes to type out. */
    private static final int REPORT_TYPING_TICKS = 300;

    /** A tooltip as the game draws it, on a plain ground. */
    private static final class Tooltip extends Screen {
        private final Supplier<List<Component>> lines;

        Tooltip(Supplier<List<Component>> lines) {
            super(Component.empty());
            this.lines = lines;
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(0, 0, width, height, BACKGROUND);
            graphics.setTooltipForNextFrame(font, lines.get(), Optional.empty(), 0, TOOLTIP_DOWN);
        }
    }

    private static final int BACKGROUND = 0xFF202020;

    @Override
    protected String name() {
        return "lang-fit";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            awaitWorld(context);
            // The recording: the report typing out at the default window, where every evidence frame is taken.
            showReport(context);
            typeOut(context, () -> false);
            int[] window = context.computeOnClient(client ->
                    new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
            int guiScale =
                    context.computeOnClient(client -> client.options.guiScale().get());
            context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            ClientWait.until(
                    context,
                    "the narrowest GUI",
                    client -> client.getWindow().getGuiScaledWidth() == WINDOW_WIDTH / GUI_SCALE);
            try {
                contracts(context);
                report(context);
                tooltips(context);
                upgradeNotes(context);
            } finally {
                context.getInput().resizeWindow(window[0], window[1]);
                context.runOnClient(client -> {
                    client.options.guiScale().set(guiScale);
                    client.gui.setScreen(null);
                });
            }
        }
    }

    private void contracts(ClientGameTestContext context) {
        // As long as a charter name may be, and a player's name in the widest letter.
        String charter = "Consolidated Deep Holdings Works".substring(0, CharterTuning.DEFAULT.maxNameLength());
        String player = "W".repeat(16);
        contract(
                context,
                "contract-none",
                new ContractState(
                        ContractState.Role.NONE,
                        "",
                        List.of(
                                new ContractState.Listing(charter, false),
                                new ContractState.Listing("Riggs and Sons", true)),
                        2,
                        List.of(),
                        0,
                        List.of(),
                        0,
                        false,
                        false,
                        Optional.of(CharterRefusal.ALREADY_ON_A_CHARTER.translationKey()),
                        ContractState.Crew.NONE));
        // The whole of a cut name, on the button that cuts it.
        hoverStill(context, "tooltip-name-button", () -> {
            Button cut = ContractShown.buttonsStarting(
                            ClientSession.screen(Minecraft.getInstance(), ContractScreen.class), "APPLY: CONSOL")
                    .getFirst();
            return new int[] {cut.getX() + cut.getWidth() / 2, cut.getY() + cut.getHeight() / 2};
        });
        contract(
                context,
                "contract-director",
                new ContractState(
                        ContractState.Role.DIRECTOR,
                        "Riggs and Sons",
                        List.of(),
                        0,
                        List.of(),
                        0,
                        List.of(player),
                        1,
                        false,
                        false,
                        Optional.of(CharterRefusal.OWES_DEBT.translationKey()),
                        ContractState.Crew.NONE));
        // And on the status line that cuts it.
        contract(
                context,
                "contract-director-long-name",
                new ContractState(
                        ContractState.Role.DIRECTOR,
                        charter,
                        List.of(),
                        0,
                        List.of(),
                        0,
                        List.of(player),
                        1,
                        false,
                        false,
                        Optional.empty(),
                        ContractState.Crew.NONE));
        hoverStill(context, "tooltip-name-status", () -> {
            ContractScreen screen = ClientSession.screen(Minecraft.getInstance(), ContractScreen.class);
            String line = screen.statusLine().getString();
            Box box = DrawnText.of(screen).stream()
                    .filter(drawn -> drawn.text().equals(line))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("the screen does not draw '" + line + "'"))
                    .box();
            return new int[] {box.x() + box.width() / 2, box.y() + box.height() / 2};
        });
    }

    /** A still with the cursor on the GUI pixel {@code at} finds, once the tooltip there has drawn. */
    private void hoverStill(ClientGameTestContext context, String still, Supplier<int[]> at) {
        int[] spot = context.computeOnClient(client -> at.get());
        ClientCursor.moveTo(context, spot[0], spot[1]);
        context.waitTick();
        resizedStill(context, still);
        ClientCursor.moveTo(context, 0, 0);
    }

    private void contract(ClientGameTestContext context, String still, ContractState state) {
        TerminalView view = new TerminalView(
                BlockPos.ZERO, ContractTerminal.TYPE.id(), Optional.empty(), List.of(), PodChoice.NONE);
        context.setScreen(() -> TerminalScreens.create(view));
        ClientWait.screen(context, ContractScreen.class);
        context.runOnClient(
                client -> ClientSession.screen(client, ContractScreen.class).show(state));
        ClientWait.until(
                context,
                "the greeting to type out",
                client -> ClientSession.screen(client, ContractScreen.class)
                        .typewriter()
                        .done());
        resizedStill(context, still);
    }

    /** The report at its longest: every cause, every line it holds, and the heaps. */
    private static void showReport(ClientGameTestContext context) {
        List<IncidentReportPayload.Line> lines = Collections.nCopies(
                IncidentReportPayload.MAX_LINES,
                new IncidentReportPayload.Line(OreType.EINSTEINIUM.itemId(), 9999, IncidentReportPayload.Kind.ORE));
        context.setScreen(() -> new IncidentReportScreen(
                new IncidentReportPayload(3, 99, lines, 99, 99, List.of(VisitCause.values())), null));
    }

    private void report(ClientGameTestContext context) {
        showReport(context);
        context.waitTicks(REPORT_TYPING_TICKS); // tick-wait: the report's typewriter has no accessor
        resizedStill(context, "incident-report");
    }

    /** The upgrade terminal's notes under a part's rows, which are drawn as they are broken and do not wrap. */
    private void upgradeNotes(ClientGameTestContext context) {
        TerminalView view = ScreenLayoutClientTest.longestSwitchView(TerminalTypes.UPGRADE_TERMINAL);
        context.setScreen(() -> TerminalScreens.create(view));
        ClientWait.screen(context, UpgradeScreen.class);
        for (ComponentTrack track :
                List.of(ComponentTrack.HEAT_SHIELD, ComponentTrack.LOCATOR, ComponentTrack.RETURN_GAUGE)) {
            context.runOnClient(
                    client -> UpgradeShown.reveal(ClientSession.screen(client, UpgradeScreen.class), track));
            context.clickScreenButton(context.computeOnClient(client -> Component.translatable(
                            "screen.deepcharter.upgrade.track",
                            Component.translatable("deepcharter.upgrade.track." + track.id())
                                    .getString(),
                            0)
                    .getString()));
            context.waitTick();
            resizedStill(context, "upgrade-note-" + track.id().replace('_', '-'));
        }
    }

    private void tooltips(ClientGameTestContext context) {
        context.setScreen(() -> new Tooltip(
                () -> Screen.getTooltipFromItem(Minecraft.getInstance(), new ItemStack(ScannerRegistry.SURVEY_SLIP))));
        context.waitTick();
        resizedStill(context, "tooltip-survey-slip");
        context.setScreen(
                () -> new Tooltip(() -> List.of(Component.translatable("effect.deepcharter.overburdened.counts"))));
        context.waitTick();
        resizedStill(context, "tooltip-load-counts");
    }
}
