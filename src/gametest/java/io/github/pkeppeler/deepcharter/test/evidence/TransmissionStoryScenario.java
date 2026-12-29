package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence scenario "m2-transmission-story" (#2752): the story below layer 2 on the real overlay, each fired by the
 * server for the charter. T19's misfire, the empty T22, the convoy's relay T26, T29 with its echo, the Lattice's T31
 * and T32, and T33; then all of them in a pod on the smallest GUI (320 x 240).
 */
public class TransmissionStoryScenario extends EvidenceScenario {
    private static final String CHARTER_NAME = "Deep Charter Co.";
    private static final List<String> ON_FOOT = List.of("t19", "t22", "t25", "t26", "t29", "t31", "t32");
    private static final String LAST = "t33";
    private static final int NARROW_WIDTH = 640;
    private static final int NARROW_HEIGHT = 480;
    private static final int NARROW_SCALE = 2;
    /** Frames recorded of each message once it has typed out. */
    private static final int TAIL_FRAMES = 6;

    @Override
    protected String name() {
        return "m2-transmission-story";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                if (Charters.found(server, player.getUUID(), CHARTER_NAME).isPresent()) {
                    throw new AssertionError("founding the charter should succeed");
                }
            });
            // The founding's welcome is not what this shows.
            ClientWait.until(context, "the welcome", client -> TransmissionOverlay.active());
            context.runOnClient(client -> TransmissionOverlay.reset());
            for (String name : ON_FOOT) {
                show(context, singleplayer, name, true);
                screenshot(context, name);
                recordTail(context);
                context.runOnClient(client -> TransmissionOverlay.reset());
            }
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
                pod.setPos(player.getX(), player.getY(), player.getZ());
                player.level().addFreshEntity(pod);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the player in the pod",
                    client -> client.player != null && client.player.getVehicle() != null);
            context.getInput().resizeWindow(NARROW_WIDTH, NARROW_HEIGHT);
            context.runOnClient(client -> client.getWindow().setGuiScale(NARROW_SCALE));
            show(context, singleplayer, LAST, false);
            narrowStill(context, LAST);
            // The others again, as from the comms log, in the pod on the smallest GUI.
            for (String name : ON_FOOT) {
                context.runOnClient(client -> {
                    String reader =
                            ClientSession.player(client).getGameProfile().name();
                    TransmissionOverlay.reset();
                    TransmissionOverlay.replay(
                            new TransmissionPayload(id(name), CHARTER_NAME, reader, 0, 0, List.of(reader), 0));
                });
                ClientWait.until(context, name + " typed", client -> TransmissionOverlay.typed());
                narrowStill(context, name);
            }
            context.runOnClient(client -> TransmissionOverlay.reset());
        }
    }

    /** A still at the window's own size, which {@link #screenshot} refuses: it is not a frame's. */
    private void narrowStill(ClientGameTestContext context, String name) {
        context.takeScreenshot(TestScreenshotOptions.of(name + "-in-a-pod-320x240")
                .disableCounterPrefix()
                .withDestinationDir(screenshotsDir()));
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name);
    }

    /** Fires {@code name} for the charter and records it typing until it is whole. */
    private void show(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, String name, boolean recorded) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            Transmissions.fire(server, charter, id(name));
        });
        ClientWait.until(
                context,
                name + " on screen",
                client -> TransmissionOverlay.transmission()
                        .filter(shown -> shown.id().getPath().equals(name))
                        .isPresent());
        ClientWait.until(context, name + " typed", client -> TransmissionOverlay.typed());
        if (recorded) {
            frame(context);
        }
    }

    private void recordTail(ClientGameTestContext context) {
        for (int i = 0; i < TAIL_FRAMES; i++) {
            frame(context);
            context.waitTick();
        }
    }
}
