package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetScreen;
import io.github.pkeppeler.deepcharter.client.pod.LiningKeys;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.Brickworks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.PressButton;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "brick-press" (#2508): the upgrade terminal's page of the brick press for a pod without a spoil
 * hopper and with one, and the part's spec sheet. Then a Mole rests at the bottom of a bore in layer 1 with a full
 * hopper and an empty rack. Its pilot presses a batch on the pod screen, starts a second, closes the screen and flies
 * up before it is done, which ends it. Lava breaks into the bore, and the bricks go over it. Last, a press with too
 * little spoil is refused.
 */
public class BrickPressScenario extends EvidenceScenario {
    private static final int[] WIDE = {854, 480};
    /** A window whose GUI is 320 x 240. */
    private static final int[] NARROW = {640, 480};

    private static final double TYPING_SECONDS = 3600;
    private static final int X = 4500;
    private static final int Z = 5300;
    private static final int FEET_Y = LAYER_ROOM_Y - 12;
    private static final int TOP_Y = FEET_Y + 12;
    private static final int RADIUS = 5;
    private static final int TICKS_PER_FRAME = 4;
    private static final int MAX_TICKS = 1200;
    private static final int BATCH = PodPressTuning.DEFAULT.batch();
    private static final float LOOK_DOWN = 25f;
    private static final float FACING_EAST = -90f;

    @Override
    protected String name() {
        return "brick-press";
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
            terminalPage(context, scene, "brick-press-terminal-no-hopper");
            singleplayer
                    .getServer()
                    .runOnServer(server -> PodComponents.install(
                            TestEntities.require(server.overworld(), scene.pod(), PodEntity.class),
                            ComponentItems.mint(server, ComponentTrack.SPOIL_HOPPER, 1, charter)));
            terminalPage(context, scene, "brick-press-terminal");
            context.setScreen(() -> new SpecSheetScreen(ComponentItems.item(ComponentTrack.BRICK_PRESS)));
            context.waitTicks(3);
            clearToasts(context);
            screenshot(context, "brick-press-spec-sheet");
            context.setScreen(() -> null);

            board(context, singleplayer, charter);
            tickFrames(context, 8);
            pressABatch(context);
            cutShort(context, singleplayer);
            coverLava(context, singleplayer);
            outOfBrick(context, singleplayer);
            refused(context, singleplayer);
        }
    }

    private void terminalPage(
            ClientGameTestContext context, UpgradeTerminalClientTest.Scene scene, String screenshotName) {
        for (int[] window : new int[][] {WIDE, NARROW}) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.waitTicks(3);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            context.runOnClient(client -> UpgradeShown.reveal(screen, ComponentTrack.BRICK_PRESS));
            context.clickScreenButton("BRICK PRESS  T0");
            ClientWait.until(
                    context,
                    "the brick press's page",
                    client -> UpgradeShown.isChosen(screen, ComponentTrack.BRICK_PRESS)
                            && screen.typewriter().done());
            clearToasts(context);
            shoot(context, window, screenshotName);
            context.runOnClient(client -> client.gui.setScreen(null));
            ClientWait.until(context, "the terminal closed", client -> client.gui.screen() == null);
        }
        context.getInput().resizeWindow(WIDE[0], WIDE[1]);
    }

    private void board(ClientGameTestContext context, TestSingleplayerContext singleplayer, CharterId charter) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            build(one);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.teleportTo(one, X, FEET_Y, Z, Set.of(), FACING_EAST, LOOK_DOWN, true);
        });
        ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, RADIUS);
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.create(PodRegistry.POD, one);
            pod.setPos(X, FEET_Y, Z);
            pod.setYRot(FACING_EAST);
            one.addFreshEntity(pod);
            PodComponents.register(pod, charter);
            pod.setFuel(100f);
            ScannerPods.fit(server, player, pod, 2);
            ScannerPods.fit(server, player, pod, ComponentTrack.SPOIL_HOPPER, 1);
            ScannerPods.fit(server, player, pod, ComponentTrack.BRICK_PRESS, 1);
            PodLining.modify(
                    pod, state -> LiningStocks.state(PodLiningTuning.DEFAULT.spoilCapacity(), 0, 0, false, false));
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod");
            }
        });
        ClientWait.until(
                context,
                "the pilot in the pod in layer 1",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && PodPress.fitted(pod)
                        && TestLayers.clientIsIn(client, 1));
        context.runOnClient(client -> {
            client.options.setCameraType(CameraType.FIRST_PERSON);
            ClientSession.player(client).setXRot(LOOK_DOWN);
        });
    }

    private PodScreen openPodScreen(ClientGameTestContext context) {
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, PodScreen.class);
        PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
        ClientWait.until(
                context, "the hopper on the screen", client -> screen.getMenu().spoil() > 0);
        context.runOnClient(client -> screen.typewriter().advance(TYPING_SECONDS));
        clearToasts(context);
        return screen;
    }

    /** A whole batch, with stills of the screen before it, during it and after it, at both sizes. */
    private void pressABatch(ClientGameTestContext context) {
        PodScreen screen = openPodScreen(context);
        screenshot(context, "brick-press-screen");
        context.getInput().resizeWindow(NARROW[0], NARROW[1]);
        context.waitTicks(3);
        resizedStill(context, "brick-press-screen-320");
        PressButton.hover(context, screen);
        context.waitTicks(2);
        resizedStill(context, "brick-press-tip-320");
        context.getInput().resizeWindow(WIDE[0], WIDE[1]);
        context.waitTicks(3);
        PressButton.hover(context, screen);
        context.waitTicks(2);
        screenshot(context, "brick-press-tip");
        tickFrames(context, 6);
        PressButton.click(context, screen);
        awaitPod(context, "three bricks pressed", pod -> PodPress.of(pod).made() == 3);
        screenshot(context, "brick-press-screen-working");
        awaitPod(context, "the batch done", pod -> !PodPress.of(pod).working());
        tickFrames(context, 4);
        screenshot(context, "brick-press-screen-done");
        context.getInput().resizeWindow(NARROW[0], NARROW[1]);
        context.waitTicks(3);
        resizedStill(context, "brick-press-screen-done-320");
        context.getInput().resizeWindow(WIDE[0], WIDE[1]);
        context.waitTicks(3);
        tickFrames(context, 6);
        // The second batch: its button is pressed here, and the rest of it runs with the screen closed.
        PressButton.click(context, screen);
        RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
        ClientWait.until(context, "the pod screen closed", client -> client.gui.screen() == null);
    }

    private void cutShort(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        awaitPod(context, "three more bricks", pod -> PodPress.of(pod).made() == 3);
        clearView(context);
        screenshot(context, "brick-press-readout");
        context.getInput().holdKey(options -> options.keyJump);
        awaitPod(context, "flying up to end the batch", pod -> !PodPress.of(pod).working());
        context.getInput().releaseKey(options -> options.keyJump);
        clearView(context);
        screenshot(context, "brick-press-cut-short");
        awaitPod(context, "the pod down again", PodEntity::onGround);
        String after = singleplayer.getServer().computeOnServer(server -> {
            PodLining.State stores = PodLining.of(pod(server));
            int bricks = stores.bricks();
            return bricks > BATCH
                            && bricks < 2 * BATCH
                            && stores.spoil()
                                    == PodLiningTuning.DEFAULT.spoilCapacity()
                                            - bricks * PodLiningTuning.DEFAULT.spoilPerBrick()
                    ? ""
                    : bricks + " bricks and " + stores.spoil() + " spoil";
        });
        if (!after.isEmpty()) {
            throw new AssertionError("a batch cut short leaves the rest as spoil, but: " + after);
        }
    }

    /** The east wall gives way to lava; one press of the lining key puts bricks from the rack over it. */
    private void coverLava(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        tickFrames(context, 10);
        clearView(context);
        float hull =
                singleplayer.getServer().computeOnServer(server -> pod(server).hull());
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            for (BlockPos cell : wall()) {
                one.setBlock(cell, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        });
        context.waitTicks(2);
        screenshot(context, "brick-press-lava");
        context.getInput().pressKey(LiningKeys.LINE);
        awaitPod(context, "the lining at work", PodLining::working);
        awaitPod(context, "the lava covered", pod -> !PodLining.working(pod));
        tickFrames(context, 4);
        clearView(context);
        screenshot(context, "brick-press-covered");
        boolean covered = singleplayer
                .getServer()
                .computeOnServer(server -> wall().stream()
                                .allMatch(cell -> TestLayers.level(server, 1)
                                        .getBlockState(cell)
                                        .is(SlagBrick.BLOCK))
                        && pod(server).hull() == hull);
        if (!covered) {
            throw new AssertionError("the pressed bricks should stand where the lava was, with no hull lost");
        }
    }

    /** Lava again and no brick left: with spoil the line names the press, with none it sends the pilot to town. */
    private void outOfBrick(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        // Else the second line says that the Brickworks has no power.
        singleplayer.getServer().runOnServer(Brickworks::wake);
        outOfBrick(context, singleplayer, PodLiningTuning.DEFAULT.spoilCapacity(), "brick-press-out-press");
        outOfBrick(context, singleplayer, 0, "brick-press-out-town");
        singleplayer.getServer().runOnServer(server -> {
            for (BlockPos cell : wall()) {
                TestLayers.level(server, 1).setBlock(cell, SlagBrick.BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        });
    }

    private void outOfBrick(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, int spoil, String screenshotName) {
        singleplayer.getServer().runOnServer(server -> {
            for (BlockPos cell : wall()) {
                TestLayers.level(server, 1).setBlock(cell, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            PodLining.modify(pod(server), state -> LiningStocks.state(spoil, 0, 0, false, false));
        });
        context.waitTicks(5);
        clearView(context);
        context.getInput().pressKey(LiningKeys.LINE);
        context.waitTicks(5);
        screenshot(context, screenshotName);
    }

    /** One block of spoil is not enough for a brick, and the screen says so. */
    private void refused(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(server -> PodLining.modify(pod(server), state -> LiningStocks.withSpoil(state, 1)));
        PodScreen screen = openPodScreen(context);
        PressButton.click(context, screen);
        ClientWait.until(
                context, "the refusal", client -> screen.getMenu().refusal().isPresent());
        for (int[] window : new int[][] {WIDE, NARROW}) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.waitTicks(3);
            shoot(context, window, "brick-press-refused");
        }
        context.getInput().resizeWindow(WIDE[0], WIDE[1]);
    }

    /** Records frames until {@code done} holds for the pilot's pod on the client. */
    private void awaitPod(ClientGameTestContext context, String what, Predicate<PodEntity> done) {
        for (int ticks = 0; ticks < MAX_TICKS; ticks++) {
            if (context.computeOnClient(client ->
                    client.player != null && client.player.getVehicle() instanceof PodEntity pod && done.test(pod))) {
                return;
            }
            context.waitTicks(1);
            if (ticks % TICKS_PER_FRAME == 0) {
                frame(context);
            }
        }
        throw new AssertionError("Timed out waiting for " + what);
    }

    private static PodEntity pod(MinecraftServer server) {
        return TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
    }

    /** The cells of the bore's east wall that the lava breaks through. */
    private static List<BlockPos> wall() {
        return List.of(new BlockPos(X + 1, FEET_Y + 1, Z - 1), new BlockPos(X + 1, FEET_Y + 1, Z));
    }

    /** A block of stone with a 2 x 2 bore down it, and lamps in its walls. */
    private static void build(ServerLevel level) {
        RoomCarver.carve(level, X - RADIUS, X + RADIUS, FEET_Y - 2, TOP_Y + 1, Z - RADIUS, Z + RADIUS, Blocks.STONE);
        RoomCarver.carve(
                level,
                new BlockPos(X - 1, FEET_Y, Z - 1),
                new BlockPos(X, TOP_Y, Z),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
        for (BlockPos lamp : new BlockPos[] {
            new BlockPos(X - 1, FEET_Y + 2, Z - 2),
            new BlockPos(X, FEET_Y + 2, Z + 1),
            new BlockPos(X - 2, FEET_Y + 5, Z)
        }) {
            level.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private void shoot(ClientGameTestContext context, int[] window, String name) {
        if (window == WIDE) {
            screenshot(context, name);
        } else {
            resizedStill(context, name + "-320");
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
