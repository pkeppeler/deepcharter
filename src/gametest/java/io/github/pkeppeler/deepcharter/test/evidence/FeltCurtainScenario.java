package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene.Scene;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Evidence scenario "felt-curtain" for #926 slice B (ADR 0179): fungal felt as a player meets it.
 *
 * <ol>
 *   <li>A kit hall in layer 1 under a shaft taller than a room may be: the pump's unattended line counts the hatch's
 *       gaps.
 *   <li>Felt across the hatch: the line reads SEALED AND QUIET, since felt closes the hall as any block does.
 *   <li>A felt curtain across a lit bore, seen on foot: the felt still; then the same bore from a pod.
 *   <li>The pod driven east pushes through the curtain without drilling it, and every felt block is still there
 *       behind it.
 * </ol>
 */
public class FeltCurtainScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 8;
    private static final int TYPING_FRAMES = 45;
    private static final float FACE_NORTH = 180f;
    private static final float FACE_EAST = -90f;
    private static final float LOOK_SLIGHTLY_DOWN = 8f;
    private static final float LOOK_DOWN = 14f;
    /** The kit's shaft goes on this far over the floor, past a room's span, so the hall is open to the outside. */
    private static final int SHAFT_TOP = 46;
    /** The row of the kit hall's ceiling over its floor, and the hatch's reach from the middle: a 5 by 5 hole. */
    private static final int HATCH_ROW = 6;

    private static final int HATCH = 2;
    /** The bore of the drive, in layer 1's room height: its west end, its length, and where the curtain hangs. */
    private static final int X = 5900;

    private static final int Z = 5900;
    private static final int FLOOR_Y = LAYER_ROOM_Y;
    private static final int LENGTH = 26;
    private static final int CURTAIN = 10;
    private static final int LIMIT_TICKS = 600;

    private int podId;

    @Override
    protected String name() {
        return "felt-curtain";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            Scene scene = singleplayer.getServer().computeOnServer(OutpostScene::stage);
            ClientWait.until(
                    context,
                    "the player in layer 1 on a charter",
                    client -> client.player != null
                            && TestLayers.clientIsIn(client, 1)
                            && ClientCharter.view().isPresent());
            singleplayer.getServer().runOnServer(server -> {
                OutpostScene.build(server, scene);
                ServerLevel one = TestLayers.level(server, 1);
                BlockPos floor = scene.floor();
                RoomCarver.carve(one, floor.offset(-1, HATCH_ROW + 1, -1), floor.offset(2, SHAFT_TOP + 1, 2), stone());
                RoomCarver.carve(one, floor.offset(0, HATCH_ROW, 0), floor.offset(1, SHAFT_TOP, 1), air());
                OutpostScene.standIn(server, scene, 0.5, 0.5, FACE_NORTH, LOOK_SLIGHTLY_DOWN);
            });
            settle(context);
            openPump(context, scene);
            screenshot(context, "felt-1-pump-hatch-open");
            context.setScreen(() -> null);

            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                BlockPos ceiling = scene.floor().above(HATCH_ROW);
                for (BlockPos pos :
                        BlockPos.betweenClosed(ceiling.offset(-HATCH, 0, -HATCH), ceiling.offset(HATCH, 0, HATCH))) {
                    one.setBlock(pos, felt(), 3);
                }
            });
            openPump(context, scene);
            screenshot(context, "felt-2-pump-sealed-and-quiet");
            context.setScreen(() -> null);

            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                build(one);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X + 0.5, FLOOR_Y, Z + 0.5, Set.of(), FACE_EAST, LOOK_DOWN, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X + LENGTH / 2, Z, LENGTH / 2 + 4);
            ClientWait.arrived(context, singleplayer.getServer());
            settle(context);
            hold(context);
            screenshot(context, "felt-3-curtain");
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X + 0.5, FLOOR_Y, Z + 0.5);
                pod.setYRot(FACE_EAST);
                one.addFreshEntity(pod);
                podId = pod.getId();
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the player riding a pod in layer 1",
                    client -> client.player != null
                            && client.player.getVehicle() instanceof PodEntity
                            && TestLayers.clientIsIn(client, 1));
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                ClientSession.player(client).setXRot(LOOK_DOWN);
                TransmissionOverlay.reset();
            });
            settle(context);
            hold(context);
            screenshot(context, "felt-4-seated");

            int curtain = feltLeft(singleplayer);
            context.getInput().holdKey(options -> options.keyUp);
            int ticks = 0;
            boolean inside = false;
            while (podX(singleplayer) < X + CURTAIN + 6 && ticks < LIMIT_TICKS) {
                context.waitTicks(TICKS_PER_FRAME);
                ticks += TICKS_PER_FRAME;
                frame(context);
                if (!inside && podX(singleplayer) > X + CURTAIN) {
                    screenshot(context, "felt-5-pushing-through");
                    inside = true;
                }
                if (drilling(singleplayer)) {
                    throw new AssertionError("the pod drilled the felt");
                }
            }
            context.getInput().releaseKey(options -> options.keyUp);
            if (podX(singleplayer) < X + CURTAIN + 6) {
                throw new AssertionError("the pod did not get through the curtain: x " + podX(singleplayer));
            }
            hold(context);
            screenshot(context, "felt-6-through");
            if (feltLeft(singleplayer) != curtain) {
                throw new AssertionError(
                        "the curtain lost felt: " + feltLeft(singleplayer) + " of " + curtain + " blocks left");
            }
        }
    }

    /** A lit bore of stone 5 wide and 5 high running east, with a curtain of felt two blocks thick across it. */
    private static void build(ServerLevel level) {
        RoomCarver.carve(
                level,
                new BlockPos(X - 3, FLOOR_Y - 2, Z - 4),
                new BlockPos(X + LENGTH + 2, FLOOR_Y + 7, Z + 4),
                stone());
        RoomCarver.carve(
                level, new BlockPos(X - 2, FLOOR_Y, Z - 2), new BlockPos(X + LENGTH, FLOOR_Y + 4, Z + 2), air());
        for (int x = X; x <= X + LENGTH; x += 6) {
            level.setBlock(new BlockPos(x, FLOOR_Y + 3, Z - 3), Blocks.GLOWSTONE.defaultBlockState(), 3);
            level.setBlock(new BlockPos(x, FLOOR_Y + 3, Z + 3), Blocks.GLOWSTONE.defaultBlockState(), 3);
        }
        RoomCarver.carve(
                level,
                new BlockPos(X + CURTAIN, FLOOR_Y, Z - 2),
                new BlockPos(X + CURTAIN + 1, FLOOR_Y + 4, Z + 2),
                felt());
    }

    private static BlockState felt() {
        return OutpostRegistry.FUNGAL_FELT.defaultBlockState();
    }

    private static BlockState stone() {
        return Blocks.STONE.defaultBlockState();
    }

    private static BlockState air() {
        return Blocks.AIR.defaultBlockState();
    }

    private int feltLeft(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            int left = 0;
            for (BlockPos pos : BlockPos.betweenClosed(
                    new BlockPos(X + CURTAIN, FLOOR_Y, Z - 2), new BlockPos(X + CURTAIN + 1, FLOOR_Y + 4, Z + 2))) {
                left += one.getBlockState(pos).is(OutpostRegistry.FUNGAL_FELT) ? 1 : 0;
            }
            return left;
        });
    }

    private double podX(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> pod(server).getX());
    }

    private boolean drilling(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> pod(server).drilling());
    }

    private PodEntity pod(MinecraftServer server) {
        return podOnServer(server, podId);
    }

    private void openPump(ClientGameTestContext context, Scene scene) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
        ClientWait.screen(context, FuelPumpScreen.class);
        for (int i = 0; i < TYPING_FRAMES; i++) {
            boolean done = context.computeOnClient(
                    client -> ClientSession.screen(client, Screen.class) instanceof TerminalViewScreen view
                            && view.typewriter().done());
            if (done) {
                break;
            }
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        hold(context);
    }

    /** Clears the transmissions and toasts, and waits until the chunks round the player are drawn. */
    private static void settle(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        BlockPos at =
                context.computeOnClient(client -> ClientSession.player(client).blockPosition());
        ClientWait.chunksAround(context, at.getX(), at.getZ(), 16);
        ClientWait.until(
                context, "every section in view rendered", client -> client.levelRenderer.hasRenderedAllSections());
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
