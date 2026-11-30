package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.RepairStationClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;

/**
 * Evidence scenario "terminal-lists" for #1616 and #1617: the repair station on each tab at the 427 by 240 GUI and at
 * 320 by 240, the smallest. A tab whose list holds more than it shows has the scroll bar beside its rows, with the
 * arrow lit toward the hidden rows; SUPPLIES is shown at its top, its middle (both arrows lit) and its end. REPAIRS is
 * shown with a pod parked and with none, when its rows say to park one.
 */
public class TerminalListsScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 6;
    private static final int TYPING_FRAMES = 200;
    private static final int OFF_SCREEN = 10_000;
    private static final int FAR = 1000;
    private static final int[][] SIZES = {{427, 240}, {320, 240}};

    @Override
    protected String name() {
        return "terminal-lists";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            RepairStationClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(RepairStationClientTest::setUp);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.station())));
            ClientWait.screen(context, RepairStationScreen.class);
            RepairStationScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, RepairStationScreen.class));
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            for (int i = 0; i < TYPING_FRAMES && !screen.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            for (int[] size : SIZES) {
                String at = size[0] + "x" + size[1];
                context.runOnClient(client -> screen.resize(size[0], size[1]));
                context.runOnClient(client -> showTop(screen, RepairStationScreen.Tab.REPAIRS));
                hold(context);
                screenshot(context, "repairs-" + at);
                context.runOnClient(client -> showTop(screen, RepairStationScreen.Tab.SUPPLIES));
                hold(context);
                screenshot(context, "supplies-top-" + at);
                int middle = context.computeOnClient(client -> (screen.rowCount() - screen.visibleRows()) / 2);
                context.runOnClient(client -> ScreenScroll.scrollTo(screen, middle));
                hold(context);
                screenshot(context, "supplies-middle-" + at);
                context.runOnClient(client -> ScreenScroll.scrollTo(screen, screen.rowCount()));
                hold(context);
                screenshot(context, "supplies-end-" + at);
            }
            // No pod parked: the REPAIRS rows say so, and SUPPLIES still sells.
            BlockPos farAway = scene.station().offset(FAR, 0, FAR);
            TerminalView away =
                    new TerminalView(farAway, TerminalTypes.REPAIR_STATION.id(), Optional.empty(), List.of());
            context.setScreen(() -> new RepairStationScreen(away));
            RepairStationScreen empty =
                    context.computeOnClient(client -> ClientSession.screen(client, RepairStationScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !empty.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            for (int[] size : SIZES) {
                context.runOnClient(client -> {
                    empty.resize(size[0], size[1]);
                    showTop(empty, RepairStationScreen.Tab.REPAIRS);
                });
                hold(context);
                screenshot(context, "repairs-no-pod-" + size[0] + "x" + size[1]);
            }
            context.setScreen(() -> null);
        }
    }

    private static void showTop(RepairStationScreen screen, RepairStationScreen.Tab tab) {
        screen.showTab(tab);
        ScreenScroll.scrollTo(screen, 0);
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
