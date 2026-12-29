package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.Payloads;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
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
    private static final int DEFAULT_WIDTH = 854;
    private static final int DEFAULT_HEIGHT = 480;
    private static final int DEFAULT_SCALE = 2;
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
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.getWindow().setGuiScale(DEFAULT_SCALE);
            });
            context.getInput().resizeWindow(DEFAULT_WIDTH, DEFAULT_HEIGHT);
            aCatchUpItsLogAndAWait(context, singleplayer);
        }
    }

    /**
     * A second charter whose crew dug to the bottom of layer 5 before these messages existed: what it is shown, what
     * its comms log then says, and a message that waits for a low hull and comes back.
     */
    private void aCatchUpItsLogAndAWait(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            if (Charters.leave(server, player.getUUID()).isPresent()
                    || Charters.found(server, player.getUUID(), "Old Hands Co.").isPresent()) {
                throw new AssertionError("founding the second charter should succeed");
            }
        });
        ClientWait.until(context, "the second welcome", client -> TransmissionOverlay.active());
        context.runOnClient(client -> TransmissionOverlay.reset());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            // It has had everything down to the breach into layer 3, and has been to the floor of layer 5 since.
            TransmissionTriggers.passTo(server, charter, 3, 0, true, List.of());
            TransmissionTriggers.file(server, charter, player.getUUID());
            CampaignBands.Band floor = CampaignBands.layer(5);
            Charters.recordDeepestPoint(server, charter, LayerTuning.DEFAULT.seaLevel() - floor.minY());
        });
        ClientWait.until(context, "the catch-up", client -> onScreen("t33"));
        ClientWait.until(context, "the catch-up typed", client -> TransmissionOverlay.typed());
        screenshot(context, "catch-up-t33-in-a-pod");
        narrow(context);
        narrowStill(context, "catch-up-t33");
        wide(context);
        context.runOnClient(client -> TransmissionOverlay.reset());

        // The founding's step popups would lie over the log.
        context.runOnClient(client -> client.gui.toastManager().clear());
        theLog(context, "Template 0", "log-t33");
        theLog(context, "Convoy Nine", "log-t25");
        theLog(context, "breaching into layer 5", "log-t29");
        // T29 again, from its row of the log.
        openLog(context);
        choose(context, "breaching into layer 5");
        context.runOnClient(client -> {
            if (client.gui.screen() != null) {
                client.gui.screen().onClose();
            }
            TransmissionOverlay.replay(Payloads.transmission(id("t29"), "Old Hands Co.", "the Director"));
        });
        ClientWait.until(context, "t29 typed", client -> onScreen("t29") && TransmissionOverlay.typed());
        screenshot(context, "t29-pay");
        narrow(context);
        narrowStill(context, "t29-pay");

        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            TransmissionOverlay.enqueue(Payloads.transmission(id("t24"), "Old Hands Co.", "the Director"));
        });
        ClientWait.until(context, "t24 on screen", client -> onScreen("t24"));
        setHull(singleplayer, 0.05f);
        ClientWait.until(context, "t24 waiting", client -> !TransmissionOverlay.drawn());
        narrowStill(context, "waits");
        setHull(singleplayer, 1f);
        ClientWait.until(context, "t24 back", client -> onScreen("t24") && TransmissionOverlay.typed());
        narrowStill(context, "back");
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    private static boolean onScreen(String name) {
        return TransmissionOverlay.drawn()
                && TransmissionOverlay.transmission()
                        .filter(shown -> shown.id().equals(id(name)))
                        .isPresent();
    }

    private static void setHull(TestSingleplayerContext singleplayer, float share) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            pod.setHull(pod.maxHull() * share);
        });
    }

    private static void narrow(ClientGameTestContext context) {
        context.getInput().resizeWindow(NARROW_WIDTH, NARROW_HEIGHT);
        context.runOnClient(client -> client.getWindow().setGuiScale(NARROW_SCALE));
        context.waitTick();
    }

    private static void wide(ClientGameTestContext context) {
        context.runOnClient(client -> client.getWindow().setGuiScale(DEFAULT_SCALE));
        context.getInput().resizeWindow(DEFAULT_WIDTH, DEFAULT_HEIGHT);
        context.waitTick();
    }

    private static void openLog(ClientGameTestContext context) {
        context.getInput().pressKey(TransmissionLogKeys.OPEN);
        ClientWait.until(context, "the comms log", client -> client.gui.screen() instanceof TransmissionLogScreen);
    }

    /** Scrolls the open log up until a row reading {@code row} shows, and presses it. */
    private static void choose(ClientGameTestContext context, String row) {
        context.runOnClient(client -> {
            if (!(client.gui.screen() instanceof TransmissionLogScreen log)) {
                throw new AssertionError("the comms log is not open");
            }
            for (int turn = 0; turn < 60; turn++) {
                for (var child : log.children()) {
                    if (child instanceof Button button
                            && button.getMessage().getString().contains(row)) {
                        button.onPress(new KeyEvent(InputConstants.KEY_RETURN, 0, 0));
                        return;
                    }
                }
                log.mouseScrolled(log.width / 2.0, 0, 0, 1);
            }
            throw new AssertionError("no row reads " + row);
        });
    }

    private void theLog(ClientGameTestContext context, String row, String still) {
        openLog(context);
        choose(context, row);
        context.waitTick();
        screenshot(context, still);
        narrow(context);
        narrowStill(context, still);
        wide(context);
        context.runOnClient(client -> client.gui.setScreen(null));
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
