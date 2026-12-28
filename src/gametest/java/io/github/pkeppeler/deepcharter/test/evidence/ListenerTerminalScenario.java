package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.server.MinecraftServer;

/**
 * Evidence scenario "listener-terminal" for #1028: the upgrade terminal's geophone track, on a Mole (the track
 * reads "GEOPHONE  --", and its column says the part needs a navigator seat and offers nothing) and on a Prospector
 * (tier 1 for sale at its price, with what it hears and how far), and the Lattice's two parts (#928) on the Prospector:
 * each at the default 427 wide GUI and the smallest, 320.
 */
public class ListenerTerminalScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 8;
    /** Where the cursor waits: off the window, so nothing shows a tooltip. */
    private static final double OFF_SCREEN = -10_000;

    private static final int[] WIDTHS = {427, 320};
    private static final int HEIGHT = 240;

    @Override
    protected String name() {
        return "listener-terminal";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UpgradeTerminalClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);
            CharterId charter = singleplayer
                    .getServer()
                    .computeOnServer(server -> PodComponents.registration(
                                    TestEntities.require(server.overworld(), scene.pod(), PodEntity.class))
                            .orElseThrow()
                            .owner());
            for (int width : WIDTHS) {
                shoot(context, scene, width, ComponentTrack.LISTENER, "GEOPHONE  --", "mole-listener-" + width);
            }
            singleplayer.getServer().runOnServer(server -> swapForProspector(server, scene, charter));
            for (int width : WIDTHS) {
                shoot(context, scene, width, ComponentTrack.LISTENER, "GEOPHONE  T0", "prospector-listener-" + width);
                shoot(
                        context,
                        scene,
                        width,
                        ComponentTrack.DAMPED_HEAD,
                        "DAMPED HEAD  T0",
                        "prospector-damped-head-" + width);
                shoot(
                        context,
                        scene,
                        width,
                        ComponentTrack.SONAR_BURST,
                        "SONAR BURST  T0",
                        "prospector-sonar-burst-" + width);
            }
            context.setScreen(() -> null);
        }
    }

    private void shoot(
            ClientGameTestContext context,
            UpgradeTerminalClientTest.Scene scene,
            int width,
            ComponentTrack track,
            String label,
            String still) {
        UpgradeScreen screen = open(context, scene, width);
        context.runOnClient(client -> UpgradeShown.reveal(screen, track));
        context.clickScreenButton(label);
        ClientWait.until(context, "the track chosen", client -> UpgradeShown.isChosen(screen, track));
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the clip is cut at fixed frames
            frame(context);
        }
        // The step popups of the scene's setup (the charter, the repairs) would cover the track list.
        context.runOnClient(client -> client.gui.toastManager().clear());
        frame(context);
        screenshot(context, still);
    }

    /** Opens the terminal at a GUI of {@code width} by 240 and waits until its intro is typed. */
    private UpgradeScreen open(ClientGameTestContext context, UpgradeTerminalClientTest.Scene scene, int width) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
        ClientWait.screen(context, UpgradeScreen.class);
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        context.runOnClient(client -> screen.resize(width, HEIGHT));
        ClientWait.until(
                context,
                "the upgrade screen finished typing",
                client -> screen.typewriter().done(),
                client -> "typewriter text '" + screen.typewriter().text() + "'");
        return screen;
    }

    /** The Mole swapped for a Prospector of the charter with no parts, so the listener's tier 1 is for sale. */
    private static void swapForProspector(
            MinecraftServer server, UpgradeTerminalClientTest.Scene scene, CharterId charter) {
        PodEntity mole = TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
        PodEntity prospector = TestEntities.create(PodRegistry.PROSPECTOR, server.overworld());
        prospector.setPos(mole.position());
        mole.discard();
        server.overworld().addFreshEntity(prospector);
        PodComponents.register(prospector, charter);
    }
}
