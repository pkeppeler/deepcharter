package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.market.ProcessorView;
import io.github.pkeppeler.deepcharter.market.WorkOrdersView;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.RepairStationClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.Payloads;
import io.github.pkeppeler.deepcharter.test.support.RepairRows;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionLogPayload;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

/**
 * Evidence scenario "terminal-lists" for #1616 and #1617: the repair station on each tab at the 427 by 240 GUI and at
 * 320 by 240, the smallest. A tab whose list holds more than it shows has the scroll bar beside its rows, with the
 * arrow lit toward the hidden rows; SUPPLIES is shown at its top, its middle (both arrows lit) and its end. REPAIRS is
 * shown with a pod parked and with none, when its rows say to park one. Then the other terminal lists at both sizes:
 * the upgrade terminal's tracks, the ore processor's withdraw list and the transmission log, each long enough to
 * scroll where the screen is small.
 */
public class TerminalListsScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 6;
    private static final int TYPING_FRAMES = 200;
    private static final int OFF_SCREEN = 10_000;
    private static final int FAR = 1000;
    private static final int TYPE_OUT_TICKS = 120;
    private static final int[][] SIZES = {{427, 240}, {320, 240}};

    @Override
    protected String name() {
        return "terminal-lists";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, HOLD_FRAMES);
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
            typeOut(context, () -> screen.typewriter().done());
            for (int[] size : SIZES) {
                String at = size[0] + "x" + size[1];
                context.runOnClient(client -> screen.resize(size[0], size[1]));
                context.runOnClient(client -> showTop(screen, RepairStationScreen.Tab.REPAIRS));
                hold(context);
                screenshot(context, "repairs-" + at);
                context.runOnClient(client -> showTop(screen, RepairStationScreen.Tab.SUPPLIES));
                hold(context);
                screenshot(context, "supplies-top-" + at);
                int middle =
                        context.computeOnClient(client -> (RepairRows.rowCount(screen) - screen.visibleRows()) / 2);
                context.runOnClient(client -> ScreenScroll.scrollTo(screen, middle));
                hold(context);
                screenshot(context, "supplies-middle-" + at);
                context.runOnClient(client -> ScreenScroll.scrollTo(screen, RepairRows.rowCount(screen)));
                hold(context);
                screenshot(context, "supplies-end-" + at);
            }
            // No pod parked: the REPAIRS rows say so, and SUPPLIES still sells.
            BlockPos farAway = scene.station().offset(FAR, 0, FAR);
            TerminalView away = new TerminalView(
                    farAway, TerminalTypes.REPAIR_STATION.id(), Optional.empty(), List.of(), PodChoice.NONE);
            context.setScreen(() -> new RepairStationScreen(away));
            RepairStationScreen empty =
                    context.computeOnClient(client -> ClientSession.screen(client, RepairStationScreen.class));
            typeOut(context, () -> empty.typewriter().done());
            for (int[] size : SIZES) {
                context.runOnClient(client -> {
                    empty.resize(size[0], size[1]);
                    showTop(empty, RepairStationScreen.Tab.REPAIRS);
                });
                hold(context);
                screenshot(context, "repairs-no-pod-" + size[0] + "x" + size[1]);
            }
            otherLists(context, scene.station());
            context.setScreen(() -> null);
        }
    }

    /** The upgrade terminal, the ore processor's withdraw list and the transmission log, at both sizes. */
    private void otherLists(ClientGameTestContext context, BlockPos at) {
        List<UpgradeView.Slot> slots = Arrays.stream(ComponentTrack.values())
                .map(track -> new UpgradeView.Slot(track, 0, 0, 3))
                .toList();
        TerminalView upgrade = new TerminalView(
                at,
                TerminalTypes.UPGRADE_TERMINAL.id(),
                Optional.of(new UpgradeView(
                        Optional.of(new UpgradeView.Pod("MOLE-0001", Chassis.MOLE.id(), 3, false, false, slots)),
                        false,
                        List.of())),
                List.of(),
                PodChoice.NONE);
        TerminalView processor = new TerminalView(
                at,
                TerminalTypes.ORE_PROCESSOR.id(),
                Optional.of(new ProcessorView(
                        new WorkOrdersView(true, List.of(), false),
                        OreType.byPrice().stream()
                                .map(ore -> new ProcessorView.Hold(ore, 12))
                                .toList(),
                        Optional.of(new ProcessorView.Bricks(0, 0, Optional.empty(), 0)),
                        ProcessorView.Sales.NONE)),
                List.of(),
                PodChoice.NONE);
        TransmissionLogPayload log = Payloads.log(
                TransmissionCatalog.all().stream().map(Transmission::id).toList(), "", "the Director");
        for (int[] size : SIZES) {
            String gui = size[0] + "x" + size[1];
            still(context, () -> new UpgradeScreen(upgrade), size, "upgrade-" + gui, null);
            still(context, () -> new OreProcessorScreen(processor), size, "processor-withdraw-" + gui, "WITHDRAW ORE");
            still(context, () -> new TransmissionLogScreen(log), size, "transmission-log-" + gui, null);
        }
    }

    /**
     * Opens a screen at {@code size}, presses {@code press} if not null, scrolls its list to the top and takes a still.
     */
    private void still(
            ClientGameTestContext context,
            Supplier<@Nullable Screen> make,
            int[] size,
            String name,
            @Nullable String press) {
        context.setScreen(make);
        context.waitTicks(TICKS_PER_FRAME);
        context.runOnClient(client -> ClientSession.screen(client, Screen.class).resize(size[0], size[1]));
        // Time for the intro to type out.
        context.waitTicks(TYPE_OUT_TICKS);
        if (press != null) {
            context.clickScreenButton(press);
        }
        context.runOnClient(client -> ScreenScroll.scrollTo(ClientSession.screen(client, Screen.class), 0));
        hold(context);
        screenshot(context, name);
    }

    private static void showTop(RepairStationScreen screen, RepairStationScreen.Tab tab) {
        screen.showTab(tab);
        ScreenScroll.scrollTo(screen, 0);
    }

    /** Holds a few frames; the scene's directive toasts arrive one by one, so each frame clears any that came. */
    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.runOnClient(client -> client.gui.toastManager().clear());
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
