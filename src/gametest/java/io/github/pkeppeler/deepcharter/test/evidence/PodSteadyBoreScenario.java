package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "pod-steady-bore" for #2257: the real player bores a Mole straight down its own lit shaft, first in
 * first person and then in the chase view, looking down the shaft so its camera stands back. Every tick gives the three
 * frames a client at 60 frames a second draws, so the recording holds what the eye saw, four times slower.
 */
public class PodSteadyBoreScenario extends EvidenceScenario {
    private static final int X = 4200;
    private static final int Z = 4200;
    private static final int FLOOR_Y = LIVE_GAUGES_FLOOR_Y + 20;
    private static final int ROCK_ROUND = 6;
    private static final int ROCK_BELOW = 8;
    private static final int SHAFT_ROWS = 9;
    /** Frames to a tick: 60 a second. */
    private static final int FRAMES_A_TICK = 3;

    private static final int TICKS_A_VIEW = 22;
    private static final float AHEAD = 20f;
    private static final float DOWN = 85f;

    @Override
    protected String name() {
        return "pod-steady-bore";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        ClientChecks.withHudHidden(context, () -> runHidden(context));
    }

    private void runHidden(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                buildShaft(one);
                server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(one, X, FLOOR_Y, Z, Set.of(), 0f, AHEAD, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, ROCK_ROUND);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X, FLOOR_Y, Z);
                pod.setFuel(100f);
                one.addFreshEntity(pod);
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
            context.getInput().holdKey(options -> options.keySprint);
            record(context, CameraType.FIRST_PERSON, AHEAD, "steady-bore-first-person");
            record(context, CameraType.THIRD_PERSON_BACK, DOWN, "steady-bore-chase");
            context.getInput().releaseKey(options -> options.keySprint);
        }
    }

    /** Records {@link #TICKS_A_VIEW} ticks of drilling in one view, and a still of it. */
    private void record(ClientGameTestContext context, CameraType view, float pitch, String still) {
        context.runOnClient(client -> {
            client.options.setCameraType(view);
            ClientSession.player(client).setXRot(pitch);
            ClientSession.player(client).xRotO = pitch;
        });
        ClientWait.until(
                context,
                "the pod drilling in " + view,
                client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                        .drilling());
        for (int tick = 0; tick < TICKS_A_VIEW; tick++) {
            context.waitTick();
            for (int frame = 1; frame <= FRAMES_A_TICK; frame++) {
                frame(context, frame / (float) FRAMES_A_TICK);
            }
        }
        screenshot(context, still);
    }

    /** Solid stone with the pod's own two-wide shaft open above it, and glowstone in the walls to see it by. */
    private static void buildShaft(ServerLevel level) {
        RoomCarver.carve(
                level,
                X - ROCK_ROUND,
                X + ROCK_ROUND,
                FLOOR_Y - ROCK_BELOW,
                FLOOR_Y + SHAFT_ROWS + 2,
                Z - ROCK_ROUND,
                Z + ROCK_ROUND,
                Blocks.STONE);
        RoomCarver.carve(level, X - 1, X, FLOOR_Y, FLOOR_Y + SHAFT_ROWS, Z - 1, Z, Blocks.AIR);
        for (int y = FLOOR_Y - ROCK_BELOW + 1; y <= FLOOR_Y + SHAFT_ROWS; y += 3) {
            level.setBlock(new BlockPos(X - 2, y, Z), Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(new BlockPos(X, y, Z + 1), Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_ALL);
        }
    }
}
