package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;

/**
 * Evidence scenario "m2-hangar-crewmate" for #1951: the hangar console of a player whose Mole works, first with no
 * crewmate to build for (the screen as it was), then with two crewmates who have none: the status and the Assemble
 * button name the first, the parts are listed, the switch's tip says what a click does, a press moves on to the next
 * and back round to the player, whose own status returns; and at the smallest GUI a crewmate with the longest name,
 * cut short on the button.
 */
public class HangarCrewmateScenario extends EvidenceScenario {
    private static final int SMALLEST_WIDTH = 320;
    private static final int SMALLEST_HEIGHT = 240;
    /** Far off the window, so nothing is pointed at. */
    private static final double OFF_SCREEN = -10_000;

    private static final List<HangarView.Crewmate> CREWMATES = List.of(
            new HangarView.Crewmate(UUID.fromString("00000000-0000-0000-0000-00000000a1e0"), "Alex"),
            new HangarView.Crewmate(UUID.fromString("00000000-0000-0000-0000-000000005a30"), "Sam"));

    @Override
    protected String name() {
        return "m2-hangar-crewmate";
    }

    @Override
    @SuppressWarnings("try") // the world only has to exist while the console is shown
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext ignored = context.worldBuilder().create()) {
            awaitWorld(context);
            showConsole(context, view(List.of()));
            screenshot(context, "before-no-crewmate-to-build-for");

            showConsole(context, view(CREWMATES));
            screenshot(context, "after-assemble-for-alex");
            tickFrames(context, 10);
            pointAt(context, "NEXT PILOT >");
            context.waitTicks(2); // tick-wait: the tip draws on the next frames
            screenshot(context, "after-switch-tip");
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            context.clickScreenButton("NEXT PILOT >");
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            context.waitTicks(2); // tick-wait: the screen lays out anew
            screenshot(context, "after-assemble-for-sam");
            tickFrames(context, 10);
            context.clickScreenButton("NEXT PILOT >");
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            context.waitTicks(2); // tick-wait: the screen lays out anew
            screenshot(context, "after-back-to-you");
            tickFrames(context, 10);

            showConsole(
                    context,
                    view(List.of(new HangarView.Crewmate(
                            UUID.fromString("00000000-0000-0000-0000-00000000b0b0"), "Bartholomew_Vane"))));
            HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            context.runOnClient(client -> screen.resize(SMALLEST_WIDTH, SMALLEST_HEIGHT));
            context.waitTicks(2); // tick-wait: the screen draws at the smallest GUI
            screenshot(context, "after-longest-name-at-320");
            context.setScreen(() -> null);
        }
    }

    private static TerminalView view(List<HangarView.Crewmate> crewmates) {
        return new TerminalView(
                BlockPos.ZERO,
                HangarTerminal.TYPE.id(),
                Optional.<TerminalFeature>of(
                        new HangarView(HangarView.MoleState.WORKING, 0, 0, HangarView.PaintOffer.NO_POD, crewmates)),
                List.of(),
                PodChoice.NONE);
    }

    private static void showConsole(ClientGameTestContext context, TerminalView view) {
        context.setScreen(() -> new HangarScreen(view));
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        ClientWait.until(
                context,
                "the hangar console typed",
                client -> screen.typewriter().done());
    }

    /** Puts the pointer on the middle of the button labelled {@code label} on the open screen. */
    private static void pointAt(ClientGameTestContext context, String label) {
        double[] at = context.computeOnClient(client -> {
            Screen screen = Objects.requireNonNull(client.gui.screen(), "a screen is open");
            Button button = ClientChecks.buttons(screen).stream()
                    .filter(each -> each.getMessage().getString().equals(label))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no button reads " + label));
            double scale = client.getWindow().getGuiScale();
            return new double[] {
                (button.getX() + button.getWidth() / 2.0) * scale, (button.getY() + button.getHeight() / 2.0) * scale
            };
        });
        context.getInput().setCursorPos(at[0], at[1]);
    }
}
