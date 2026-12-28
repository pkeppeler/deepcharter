package io.github.pkeppeler.deepcharter.test.evidence;

import static io.github.pkeppeler.deepcharter.test.support.Inputs.BACK;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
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
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "pod-over-shaft" (#2694): seen from the side, its shaft cut open behind glass, a Mole drives forward over a shaft of its own size,
 * backs over it, stops on it, and goes down it when its pilot holds sprint alone. The pod as the client draws it stays
 * level through every crossing. Then the player drives onto the shaft themselves, and reads how to go down.
 */
public class PodOverShaftScenario extends EvidenceScenario {
    private static final int X = 26000;
    private static final int Z = 27000;
    private static final int FLOOR_Y = LIVE_GAUGES_FLOOR_Y;
    private static final int HALF = 10;
    private static final int HEIGHT = 8;
    private static final int DEPTH = 5;
    private static final int TICKS_PER_FRAME = 2;
    /** Frames a crossing may take: many more than the slow reverse needs. */
    private static final int MAX_FRAMES = 300;

    private static final float SOUTH = 0f;
    /** Blocks from the shaft's middle to where a crossing begins and ends. */
    private static final double RUN = 5;

    private static final Vec3 START = new Vec3(X, FLOOR_Y, Z - RUN);

    @Override
    protected String name() {
        return "pod-over-shaft";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            Vec3 feet = new Vec3(X + 7, FLOOR_Y - 0.6, Z);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                carve(one);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(one, feet.x, feet.y, feet.z, Set.of(), 90f, 6f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, HALF);
            for (int dz : new int[] {-HALF, 0, HALF}) {
                ClientWait.entityTicking(
                        context,
                        singleplayer.getServer(),
                        server -> TestLayers.level(server, 1),
                        new BlockPos(X, FLOOR_Y, Z + dz));
            }
            int podId = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(START);
                pod.setYRot(SOUTH);
                one.addFreshEntity(pod);
                return pod.getId();
            });
            MockPlayer pilot = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                MockPlayer rider = MockPlayers.join(server, "Pilot", one, START, SOUTH);
                if (!rider.player().startRiding(podOnServer(server, podId))) {
                    throw new AssertionError("the pilot could not board the pod");
                }
                return rider;
            });
            try {
                setHudHidden(context, true);
                context.waitTicks(40);
                cross(context, singleplayer, pilot, podId, FORWARD, Z + RUN, "forward");
                cross(context, singleplayer, pilot, podId, BACK, Z - RUN, "reverse");
                // It stops on the shaft from the slow reverse: a frame's ticks at the cruise could carry it past.
                cross(context, singleplayer, pilot, podId, FORWARD, Z + 2.5, "again");
                cross(context, singleplayer, pilot, podId, BACK, Z + 0.2, "stops");
                screenshot(context, "pod-over-shaft-at-rest");
                down(context, singleplayer, pilot, podId);
            } finally {
                // Off the seat first: a player who leaves the game takes the vehicle they ride with them.
                singleplayer.getServer().runOnServer(server -> {
                    pilot.player().stopRiding();
                    pilot.leave();
                });
                setHudHidden(context, false);
            }
            fromTheSeat(context, singleplayer, podId);
        }
    }

    /**
     * Drives the pod with {@code keys} until it is at {@code to} on the z axis; it must stay level all the way, on the
     * client too. By place, not by ticks: a frame costs ticks of its own.
     */
    private void cross(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            MockPlayer pilot,
            int podId,
            Input keys,
            double to,
            String what) {
        double way = Math.signum(to - podZ(singleplayer, podId));
        singleplayer.getServer().runOnServer(server -> pilot.setInput(keys));
        boolean shot = false;
        for (int i = 0; (to - podZ(singleplayer, podId)) * way > 0; i++) {
            if (i > MAX_FRAMES) {
                throw new AssertionError("the pod never got to z " + to + " (" + what + ")");
            }
            context.waitTicks(1);
            frame(context);
            if (!shot && (podZ(singleplayer, podId) - Z) * way > -0.3) {
                shot = true;
                screenshot(context, "pod-over-shaft-" + what);
            }
            requireLevel(context, podId, what);
        }
        singleplayer.getServer().runOnServer(server -> pilot.releaseInput());
        for (int i = 0; i < 6; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
            requireLevel(context, podId, what);
        }
    }

    private static double podZ(TestSingleplayerContext singleplayer, int podId) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> podOnServer(server, podId).getZ());
    }

    private static void requireLevel(ClientGameTestContext context, int podId, String what) {
        double y = clientEntity(context, podId, PodEntity.class).getY();
        if (Math.abs(y - FLOOR_Y) > 1e-3) {
            throw new AssertionError("the pod should roll over the shaft (" + what + "), the client draws it at y " + y
                    + ", the floor is at " + FLOOR_Y);
        }
    }

    private void down(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, MockPlayer pilot, int podId) {
        singleplayer.getServer().runOnServer(server -> pilot.setInput(SPRINT));
        for (int i = 0; i < 20; i++) {
            context.waitTicks(1);
            frame(context);
            if (i == 3) {
                screenshot(context, "pod-over-shaft-goes-down");
            }
        }
        singleplayer.getServer().runOnServer(server -> pilot.releaseInput());
        double y = singleplayer
                .getServer()
                .computeOnServer(server -> podOnServer(server, podId).getY());
        if (y > FLOOR_Y - DEPTH + 1e-3) {
            throw new AssertionError("sprint should take the pod down the shaft, it is at y " + y);
        }
        for (int i = 0; i < 6; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }

    /** The player drives onto the shaft with the real keys and stops: level on their own client, and told what to do. */
    private void fromTheSeat(ClientGameTestContext context, TestSingleplayerContext singleplayer, int podId) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = podOnServer(server, podId);
            pod.setPos(START);
            player.setGameMode(GameType.SURVIVAL);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not take the seat");
            }
        });
        ClientWait.until(
                context,
                "the player in the pod's seat at the start",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && pod.position().distanceTo(START) < 0.1);
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        context.waitTicks(20);
        context.getInput().holdKey(options -> options.keyUp);
        for (int i = 0; podZ(singleplayer, podId) < Z - 0.2; i++) {
            if (i > MAX_FRAMES) {
                throw new AssertionError("the player's pod never got to the shaft");
            }
            context.waitTicks(1);
            requireLevel(context, podId, "from the seat");
        }
        context.getInput().releaseKey(options -> options.keyUp);
        // The cue comes every 40 ticks at rest and shows for 60.
        context.waitTicks(45);
        requireLevel(context, podId, "at rest under the player");
        // What greets a new player would cover the pod.
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            TransmissionOverlay.reset();
        });
        screenshot(context, "pod-over-shaft-seat");
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
    }

    /**
     * A lit stone room with a 2 x 2 shaft in the middle of its floor. The floor ends beside the shaft in a pit, for the
     * camera, and the shaft's wall on that side is glass, so that it is seen in section.
     */
    private static void carve(ServerLevel one) {
        fill(one, X - HALF, X + HALF, FLOOR_Y - DEPTH - 2, FLOOR_Y - 1, Z - HALF, Z + HALF, Blocks.STONE);
        fill(one, X - HALF, X + HALF, FLOOR_Y, FLOOR_Y + HEIGHT, Z - HALF, Z + HALF, Blocks.AIR);
        fill(one, X + 2, X + HALF, FLOOR_Y - DEPTH, FLOOR_Y - 1, Z - HALF, Z + HALF, Blocks.AIR);
        fill(one, X - 1, X, FLOOR_Y - DEPTH, FLOOR_Y - 1, Z - 1, Z, Blocks.AIR);
        fill(one, X + 1, X + 1, FLOOR_Y - DEPTH, FLOOR_Y - 1, Z - 1, Z, Blocks.GLASS);
        for (int dx = -HALF + 2; dx < HALF; dx += 4) {
            for (int dz = -HALF + 2; dz < HALF; dz += 4) {
                BlockPos lamp = new BlockPos(X + dx, FLOOR_Y + 4, Z + dz);
                one.setBlock(lamp, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15), 3);
                if (dx > 2) {
                    one.setBlock(lamp.below(6), Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15), 3);
                }
            }
        }
    }

    private static void fill(ServerLevel one, int x1, int x2, int y1, int y2, int z1, int z2, Block block) {
        RoomCarver.carve(one, new BlockPos(x1, y1, z1), new BlockPos(x2, y2, z2), block.defaultBlockState());
    }
}
