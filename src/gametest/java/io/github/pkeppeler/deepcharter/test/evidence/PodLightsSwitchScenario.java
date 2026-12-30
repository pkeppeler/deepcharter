package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LightsButton;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "pod-lights-switch" (#2820): a Mole with a tier 2 lamp in a dark hall of layer 1. Its pilot sees
 * the hall lit from the cab, turns the LIGHTS switch of the pod screen off, gets the one line on the dark there, sees
 * the hall dark with LIGHTS OFF on the readout, and lights the lamps again. Stills of the screen and the cab at the
 * default window and the 320 x 240 GUI.
 */
public class PodLightsSwitchScenario extends EvidenceScenario {
    private static final int[] WIDE = {854, 480};
    /** A window whose GUI is 320 x 240. */
    private static final int[] NARROW = {640, 480};

    private static final double TYPING_SECONDS = 3600;
    private static final int X = 4500;
    private static final int Z = 6300;
    private static final int FEET_Y = LAYER_ROOM_Y;
    private static final int HALF_LENGTH = 11;
    private static final int HALF_WIDTH = 5;
    private static final int HEIGHT_ROWS = 6;
    private static final float FACING_EAST = -90f;
    private static final float LOOK_DOWN = 8f;
    private static final int HOLD_FRAMES = 10;

    @Override
    protected String name() {
        return "pod-lights-switch";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            board(context, singleplayer);
            screenStill(context, "pod-lights-no-part");
            singleplayer
                    .getServer()
                    .runOnServer(server -> ScannerPods.fit(
                            server,
                            server.getPlayerList().getPlayers().getFirst(),
                            pod(server),
                            ComponentTrack.LIGHTS,
                            2));
            awaitLamps(context, true);
            clearView(context);
            tickFrames(context, HOLD_FRAMES);
            clearedStill(context, "pod-lights-hall-lit");
            outside(context, "pod-lights-outside-lit");

            PodScreen screen = openPodScreen(context);
            screenshot(context, "pod-lights-screen-on");
            tickFrames(context, 4);
            LightsButton.click(context, screen);
            awaitLamps(context, false);
            // Off the button, so its tooltip leaves the still.
            context.getInput().setCursorPos(0, 0);
            context.waitTicks(3);
            tickFrames(context, HOLD_FRAMES);
            screenshot(context, "pod-lights-screen-off");
            context.getInput().resizeWindow(NARROW[0], NARROW[1]);
            context.waitTicks(3);
            resizedStill(context, "pod-lights-screen-off-320");
            context.getInput().resizeWindow(WIDE[0], WIDE[1]);
            context.waitTicks(3);
            close(context);

            clearToasts(context);
            tickFrames(context, HOLD_FRAMES);
            screenshot(context, "pod-lights-hall-dark");
            context.getInput().resizeWindow(NARROW[0], NARROW[1]);
            context.waitTicks(3);
            resizedStill(context, "pod-lights-hall-dark-320");
            context.getInput().resizeWindow(WIDE[0], WIDE[1]);
            context.waitTicks(3);

            outside(context, "pod-lights-outside-dark");

            PodScreen again = openPodScreen(context);
            LightsButton.click(context, again);
            awaitLamps(context, true);
            close(context);
            clearView(context);
            tickFrames(context, HOLD_FRAMES);
            singleplayer.getServer().runOnServer(server -> pod(server).setStranded(true));
            screenStill(context, "pod-lights-no-power");
            tooltipStill(context);
            onACrawler(context, singleplayer);
        }
    }

    /** The pod screen as it is now, at both sizes, and closed again. */
    private void screenStill(ClientGameTestContext context, String still) {
        openPodScreen(context);
        clearedStill(context, still);
        context.getInput().resizeWindow(NARROW[0], NARROW[1]);
        context.waitTicks(3);
        resizedStill(context, still + "-320");
        context.getInput().resizeWindow(WIDE[0], WIDE[1]);
        context.waitTicks(3);
        close(context);
    }

    /** The switch of the dry Mole under the cursor, with the tooltip that says what to do. */
    private void tooltipStill(ClientGameTestContext context) {
        PodScreen screen = openPodScreen(context);
        LightsButton.hover(context, screen);
        context.waitTicks(3);
        screenshot(context, "pod-lights-tooltip");
        close(context);
    }

    /** The pilot of a Crawler, whose two seat buttons share the screen with the switch. */
    private void onACrawler(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel one = TestLayers.level(server, 1);
            PodEntity mole = pod(server);
            player.stopRiding();
            mole.discard();
            PodEntity crawler = TestEntities.create(PodRegistry.CRAWLER, one);
            crawler.setPos(X - HALF_LENGTH + 3, FEET_Y, Z);
            crawler.setYRot(FACING_EAST);
            one.addFreshEntity(crawler);
            PodComponents.register(
                    crawler,
                    Charters.charterOfOrThrow(server, player.getUUID())
                            .orElseThrow()
                            .id());
            crawler.setFuel(100f);
            ScannerPods.fit(server, player, crawler, ComponentTrack.LIGHTS, 2);
            if (!player.startRiding(crawler)) {
                throw new AssertionError("the player could not mount the Crawler");
            }
        });
        ClientWait.until(
                context,
                "the pilot in the Crawler",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && pod.getType() == PodRegistry.CRAWLER);
        screenStill(context, "pod-lights-crawler");
    }

    private static PodEntity pod(MinecraftServer server) {
        return TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
    }

    /** The pod from in front, where its lamp lenses and beam show, then back to the cab. */
    private void outside(ClientGameTestContext context, String still) {
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        context.waitTicks(10);
        clearedStill(context, still);
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        context.waitTicks(3);
    }

    /** A still with the old chat and popups off it. */
    private void clearedStill(ClientGameTestContext context, String still) {
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
        clearToasts(context);
        context.waitTicks(1);
        screenshot(context, still);
    }

    private void board(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            build(one);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.teleportTo(one, X, FEET_Y, Z, Set.of(), FACING_EAST, LOOK_DOWN, true);
        });
        ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, HALF_LENGTH);
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            if (Charters.found(server, player.getUUID(), "Lamplight").isPresent()) {
                throw new AssertionError("founding the charter was refused");
            }
            PodEntity pod = TestEntities.create(PodRegistry.POD, one);
            pod.setPos(X - HALF_LENGTH + 3, FEET_Y, Z);
            pod.setYRot(FACING_EAST);
            one.addFreshEntity(pod);
            PodComponents.register(
                    pod,
                    Charters.charterOfOrThrow(server, player.getUUID())
                            .orElseThrow()
                            .id());
            pod.setFuel(100f);
            ScannerPods.fit(server, player, pod, 2);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod");
            }
        });
        ClientWait.until(
                context,
                "the pilot in the pod in layer 1",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity
                        && TestLayers.clientIsIn(client, 1));
        context.runOnClient(client -> {
            client.options.setCameraType(CameraType.FIRST_PERSON);
            ClientSession.player(client).setYRot(FACING_EAST);
            ClientSession.player(client).setXRot(LOOK_DOWN);
        });
    }

    /** Waits until the client's block light at the pod says the lamps are {@code lit}. */
    private static void awaitLamps(ClientGameTestContext context, boolean lit) {
        ClientWait.until(
                context,
                lit ? "the lamps' light round the pod" : "the dark round the pod",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && pod.level()
                                                .getBrightness(
                                                        LightLayer.BLOCK,
                                                        pod.blockPosition().above())
                                        > 0
                                == lit);
        context.waitTicks(5);
    }

    private PodScreen openPodScreen(ClientGameTestContext context) {
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, PodScreen.class);
        PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
        ClientWait.until(
                context, "the tank on the screen", client -> screen.getMenu().tankTenths() > 0);
        context.runOnClient(client -> screen.typewriter().advance(TYPING_SECONDS));
        clearToasts(context);
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(2);
        return screen;
    }

    private static void close(ClientGameTestContext context) {
        RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
        ClientWait.until(context, "the pod screen closed", client -> client.gui.screen() == null);
    }

    /** A long hall of stone with pillars down its sides, and no light of its own. */
    private static void build(ServerLevel level) {
        RoomCarver.carve(
                level,
                X - HALF_LENGTH - 1,
                X + HALF_LENGTH + 1,
                FEET_Y - 1,
                FEET_Y + HEIGHT_ROWS,
                Z - HALF_WIDTH - 1,
                Z + HALF_WIDTH + 1,
                Blocks.STONE);
        RoomCarver.carve(
                level,
                new BlockPos(X - HALF_LENGTH, FEET_Y, Z - HALF_WIDTH),
                new BlockPos(X + HALF_LENGTH, FEET_Y + HEIGHT_ROWS - 1, Z + HALF_WIDTH),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
        for (int x = X - HALF_LENGTH + 7; x <= X + HALF_LENGTH; x += 5) {
            for (int side : new int[] {-HALF_WIDTH + 1, HALF_WIDTH - 1}) {
                for (int y = 0; y < HEIGHT_ROWS; y++) {
                    level.setBlock(
                            new BlockPos(x, FEET_Y + y, Z + side),
                            Blocks.DEEPSLATE_BRICKS.defaultBlockState(),
                            Block.UPDATE_ALL);
                }
            }
        }
    }

    /** Takes what a new charter is sent, and its toasts, off the view. */
    private static void clearView(ClientGameTestContext context) {
        clearToasts(context);
        context.runOnClient(client -> TransmissionOverlay.reset());
        context.waitTicks(1);
    }

    private static void clearToasts(ClientGameTestContext context) {
        context.runOnClient(client -> client.gui.toastManager().clear());
    }
}
