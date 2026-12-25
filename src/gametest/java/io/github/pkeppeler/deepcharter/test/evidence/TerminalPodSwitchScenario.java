package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.TerminalPodSwitchClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Evidence scenario "terminal-pod-switch" for #1657: two of the charter's pods are parked at a fuel pump. The screen
 * names the nearer one in its header switch and shows its tank; a press on the switch moves the pump to the other pod,
 * and the tank line follows. The pick is the player's active pod, so the repair station and the upgrade terminal then
 * serve it too (each at 427 and 320 wide); the ore processor, which works every parked hold, names both.
 */
public class TerminalPodSwitchScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 8;
    private static final int[] WIDTHS = {427, 320};
    private static final int HEIGHT = 240;
    /** Where the cursor waits: off the window, so nothing shows a tooltip. */
    private static final double OFF_SCREEN = -10_000;

    @Override
    protected String name() {
        return "terminal-pod-switch";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            TerminalPodSwitchClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(TerminalPodSwitchClientTest::setUp);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
            ClientWait.screen(context, FuelPumpScreen.class);
            String first = scene.nearName() + "  1/2 >";
            TerminalPodSwitchClientTest.awaitSwitch(context, first);
            FuelPumpScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, FuelPumpScreen.class));
            typeOut(context, () -> screen.typewriter().done());
            hold(context);
            screenshot(context, "switch-own-pod");

            context.clickScreenButton(first);
            TerminalPodSwitchClientTest.awaitSwitch(context, scene.farName() + "  2/2 >");
            hold(context);
            screenshot(context, "switch-other-pod");

            // The pick is the player's active pod: the repair station and the upgrade terminal serve it too, at the
            // default GUI and the smallest.
            for (int width : WIDTHS) {
                open(context, scene.station(), RepairStationScreen.class, width);
                awaitPicked(context, scene.farName());
                hold(context);
                screenshot(context, "repair-station-" + width);
                open(context, scene.upgrade(), UpgradeScreen.class, width);
                awaitPicked(context, scene.farName());
                hold(context);
                screenshot(context, "upgrade-terminal-" + width);
            }

            // The processor works every parked hold and names them.
            open(context, scene.processor(), OreProcessorScreen.class, WIDTHS[0]);
            hold(context);
            screenshot(context, "ore-processor-holds");
            context.setScreen(() -> null);
        }
    }

    /** Waits until the switch names {@code pod}, the second of two: a narrow screen's switch leaves the count out. */
    private static void awaitPicked(ClientGameTestContext context, String pod) {
        List<String> labels = context.computeOnClient(client -> List.of(
                Component.translatable("screen.deepcharter.terminal.pod_switch", pod, 2, 2)
                        .getString(),
                Component.translatable("screen.deepcharter.terminal.pod_switch_short", pod)
                        .getString()));
        ClientWait.until(
                context,
                "the pod switch naming " + pod,
                client -> client.gui.screen() != null
                        && ClientChecks.buttons(Objects.requireNonNull(client.gui.screen())).stream()
                                .anyMatch(button ->
                                        labels.contains(button.getMessage().getString())));
    }

    /** Opens the terminal at {@code pos} at a GUI of {@code width} by {@link #HEIGHT}, the cursor off the window. */
    private static void open(ClientGameTestContext context, BlockPos pos, Class<? extends CrtScreen> type, int width) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(pos)));
        ClientWait.screen(context, type);
        context.runOnClient(client -> ClientSession.screen(client, type).resize(width, HEIGHT));
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
    }

    /** Clears the toasts (the setup's repaired pump completes a handbook step), then lets the screen settle. */
    private void hold(ClientGameTestContext context) {
        context.runOnClient(client -> client.gui.toastManager().clear());
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
