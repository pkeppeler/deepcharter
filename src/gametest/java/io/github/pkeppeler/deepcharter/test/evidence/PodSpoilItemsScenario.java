package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "pod-spoil-items" (#2274): a pilot with a spoil hopper drills down through bands of stone,
 * andesite, dirt and diorite. Seated, the rack's slag brick is a slot by the hotbar with its count and key; the pod
 * screen, opened between drilling legs, shows the mined blocks filling the hopper's slots. Stills of the screen at GUI
 * scales 2 and 4.
 */
public class PodSpoilItemsScenario extends EvidenceScenario {
    private static final int X = 4700;
    private static final int Z = 4800;
    private static final int FLOOR_Y = LAYER_ROOM_Y;
    private static final int RADIUS = 6;
    private static final int DEPTH = 18;
    private static final int TICKS_PER_FRAME = 4;
    private static final int MAX_TICKS = 2000;
    private static final int BRICKS = 13;
    private static final float LOOK_DOWN = 30f;
    private static final float FACING_EAST = -90f;
    /** The bands the pod drills through, from the top, each {@link #BAND} rows. */
    private static final Block[] BANDS = {Blocks.STONE, Blocks.ANDESITE, Blocks.DIRT, Blocks.DIORITE};

    private static final int BAND = 3;
    private static final int LEG = 3;
    private static final int LEGS = 4;

    @Override
    protected String name() {
        return "pod-spoil-items";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                build(one);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X, FLOOR_Y, Z, Set.of(), FACING_EAST, LOOK_DOWN, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, RADIUS);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X, FLOOR_Y, Z);
                pod.setYRot(FACING_EAST);
                one.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ComponentTrack.SPOIL_HOPPER, 1);
                pod.setFuel(100f);
                PodLining.modify(pod, state -> LiningStocks.state(0, BRICKS, 0, false, false));
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the pilot seated in the pod in layer 1",
                    client -> client.player != null
                            && client.player.getVehicle() instanceof PodEntity
                            && TestLayers.clientIsIn(client, 1));
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.FIRST_PERSON);
                ClientSession.player(client).setXRot(LOOK_DOWN);
            });
            context.waitTicks(60);
            screenshot(context, "pod-spoil-items-seated");

            for (int leg = 1; leg <= LEGS; leg++) {
                double target = FLOOR_Y - leg * LEG;
                context.getInput().holdKey(options -> options.keySprint);
                for (int ticks = 0; feetY(singleplayer) > target + 0.01; ticks += TICKS_PER_FRAME) {
                    if (ticks > MAX_TICKS) {
                        throw new AssertionError("The pod did not drill to " + target);
                    }
                    context.waitTicks(TICKS_PER_FRAME);
                    frame(context);
                }
                context.getInput().releaseKey(options -> options.keySprint);
                openScreen(context);
                for (int i = 0; i < 10; i++) {
                    context.waitTicks(TICKS_PER_FRAME);
                    frame(context);
                }
                if (leg < LEGS) {
                    context.setScreen(() -> null);
                }
            }

            screenshot(context, "pod-spoil-items-scale-2");
            // Scale 4 needs twice the window, which is not an evidence frame's size: take the still past the frames'
            // check and put it with the others.
            context.getInput().resizeWindow(1708, 960);
            context.runOnClient(client -> client.options.guiScale().set(4));
            context.waitTicks(20);
            keep(context.takeScreenshot("pod-spoil-items-scale-4"), "pod-spoil-items-scale-4.png");
            context.getInput().resizeWindow(854, 480);
            context.runOnClient(client -> client.options.guiScale().set(2));
            context.setScreen(() -> null);
        }
    }

    private void keep(Path taken, String name) {
        try {
            Path stills = Path.of(System.getenv("DEEPCHARTER_EVIDENCE_DIR"), name(), "screenshots");
            Files.copy(taken, stills.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The inventory key from the seat opens the pod screen. */
    private static void openScreen(ClientGameTestContext context) {
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, PodScreen.class);
    }

    private static double feetY(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> TestEntities.vehicle(
                                server.getPlayerList().getPlayers().getFirst())
                        .getY());
    }

    /** Bands of rock under an open, lit room. */
    private static void build(ServerLevel level) {
        for (int depth = 1; depth <= DEPTH; depth++) {
            Block rock = BANDS[(depth - 1) / BAND % BANDS.length];
            RoomCarver.carve(
                    level, X - RADIUS, X + RADIUS, FLOOR_Y - depth, FLOOR_Y - depth, Z - RADIUS, Z + RADIUS, rock);
        }
        RoomCarver.carve(
                level,
                new BlockPos(X - RADIUS, FLOOR_Y, Z - RADIUS),
                new BlockPos(X + RADIUS, FLOOR_Y + 9, Z + RADIUS),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
        for (BlockPos lamp : new BlockPos[] {
            new BlockPos(X + RADIUS, FLOOR_Y + 3, Z),
            new BlockPos(X - RADIUS, FLOOR_Y + 3, Z),
            new BlockPos(X, FLOOR_Y + 3, Z + RADIUS),
            new BlockPos(X, FLOOR_Y + 3, Z - RADIUS),
            new BlockPos(X - 2, FLOOR_Y - 4, Z),
            new BlockPos(X + 1, FLOOR_Y - 9, Z)
        }) {
            level.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), 3);
        }
    }
}
