package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.BoreFrames;
import io.github.pkeppeler.deepcharter.test.support.BoreFrames.Frame;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #2257: the hull does not judder against its rider's camera while the pod bores straight down. The
 * real player holds sprint in a Mole at the foot of its own shaft, and every tick the frames a client at 60 and at 120
 * frames a second would draw are walked ({@link BoreFrames}), across whole slabs and the drops between them:
 *
 * <ul>
 *   <li>in first person, and in the chase view a shaft wall sends to the rider's eyes (ADR 0169), the hull keeps its
 *       place from the camera, to {@link #AT_EYES_STEP};
 *   <li>in the chase view looking down the shaft, where the camera stands back, the hull shakes, by no more in a frame
 *       than {@link #CHASE_STEP_60} and {@link #CHASE_STEP_120}: slow enough that the frames read as one moving hull.
 *   <li>in every view the camera itself only ever sinks: it never steps back up and never moves sideways, so the rock
 *       does not judder past a hull that keeps its place.
 * </ul>
 *
 * The shake it guards against moved the hull 0.055 blocks in a frame at 60 a second, and turned it back on three frames
 * in four, a doubled picture.
 */
public class SteadyBoreClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("SteadyBoreClientTest");
    private static final int FLOOR_Y = TestLayers.worldY(1, 40);
    /** Rock left under the pod: more than the watches bore. */
    private static final int ROCK_BELOW = 14;
    /** Rows of the shaft already open over the pod, so the chase view has its whole distance looking down it. */
    private static final int SHAFT_ROWS = 9;

    private static final int ROCK_ROUND = 6;
    /** Ticks a view is watched for at each rate: a slab of stone takes about 52 with its drop, so each sees both. */
    private static final int WATCH_TICKS = 60;

    /** The most the hull may move from a camera at the eyes in one frame, in blocks: rounding, no more. */
    private static final double AT_EYES_STEP = 1e-3;

    /** The most the hull may move from the standing-back camera in one frame at 60 frames a second, in blocks. */
    private static final double CHASE_STEP_60 = 0.015;

    /** As {@link #CHASE_STEP_60}, at 120. */
    private static final double CHASE_STEP_120 = 0.0075;

    /** How far the camera may move up or sideways in one frame of a straight-down bore, in blocks: rounding. */
    private static final double CAMERA_ROUNDING = 1e-3;

    private static final float AHEAD = 10f;
    private static final float DOWN = 85f;

    /** One way of watching the bore, and whether the shaft leaves its camera back from the rider's eyes. */
    private enum View {
        FIRST_PERSON(CameraType.FIRST_PERSON, AHEAD, false),
        CHASE_AT_THE_WALL(CameraType.THIRD_PERSON_BACK, AHEAD, false),
        CHASE_DOWN_THE_SHAFT(CameraType.THIRD_PERSON_BACK, DOWN, true);

        private final CameraType type;
        private final float pitch;
        private final boolean back;

        View(CameraType type, float pitch, boolean back) {
            this.type = type;
            this.pitch = pitch;
            this.back = back;
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        // Put back the view this test found: the next class in this client JVM renders from it.
        CameraType original = context.computeOnClient(client -> client.options.getCameraType());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the world settles before the shaft is carved
            seatInShaft(context, singleplayer);
            context.getInput().holdKey(options -> options.keySprint);
            ClientWait.until(
                    context,
                    "the pod drilling",
                    client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                            .drilling());
            List<String> failures = new ArrayList<>();
            for (View view : View.values()) {
                watch(context, view, 60, view.back ? CHASE_STEP_60 : AT_EYES_STEP, failures);
                watch(context, view, 120, view.back ? CHASE_STEP_120 : AT_EYES_STEP, failures);
            }
            require(failures.isEmpty(), String.join("; ", failures));
        } finally {
            context.getInput().releaseKey(options -> options.keySprint);
            context.runOnClient(client -> client.options.setCameraType(original));
        }
    }

    /** Seats the player in a Mole at the foot of a two-wide shaft in solid stone. */
    private static void seatInShaft(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            RoomCarver.carve(
                    one,
                    -ROCK_ROUND,
                    ROCK_ROUND,
                    FLOOR_Y - ROCK_BELOW,
                    FLOOR_Y + ROCK_BELOW,
                    -ROCK_ROUND,
                    ROCK_ROUND,
                    Blocks.STONE);
            RoomCarver.carve(one, -1, 0, FLOOR_Y, FLOOR_Y + SHAFT_ROWS, -1, 0, Blocks.AIR);
        });
        ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, ROCK_ROUND);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.teleportTo(TestLayers.level(server, 1), 0, FLOOR_Y, 0, Set.of(), 0f, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            PodEntity pod = TestEntities.create(PodRegistry.POD, one);
            pod.setPos(0, FLOOR_Y, 0);
            pod.setFuel(100f);
            one.addFreshEntity(pod);
            require(
                    server.getPlayerList().getPlayers().getFirst().startRiding(pod),
                    "the player could not mount the pod");
        });
        ClientWait.until(
                context,
                "the player riding a pod in layer 1",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity
                        && TestLayers.clientIsIn(client, 1));
    }

    /**
     * Bores on in {@code view} for {@link #WATCH_TICKS}, walking its frames at {@code rate} a second, and notes in
     * {@code failures} a frame that moves the hull more than {@code most}. One rate at a time: the pod's animation runs
     * on from frame to frame, so a second walk over the same tick would find it already at the tick's end.
     */
    private static void watch(ClientGameTestContext context, View view, int rate, double most, List<String> failures) {
        context.runOnClient(client -> {
            client.options.setCameraType(view.type);
            ClientSession.player(client).setXRot(view.pitch);
            ClientSession.player(client).xRotO = view.pitch;
        });
        context.waitTick(); // tick-wait: the new view's first tick
        List<Frame> frames = new ArrayList<>();
        for (int tick = 0; tick < WATCH_TICKS; tick++) {
            context.waitTick(); // tick-wait: the frames of each tick are walked
            context.runOnClient(client -> frames.addAll(BoreFrames.ofTick(client, rate)));
        }
        judge(view, rate, frames, most, failures);
    }

    private static void judge(View view, int rate, List<Frame> frames, double most, List<String> failures) {
        String what = view + " at " + rate + " frames a second";
        long drilling = frames.stream().filter(Frame::drilling).count();
        require(
                drilling > frames.size() / 2 && drilling < frames.size(),
                what + ": drilling in " + drilling + " of " + frames.size() + " frames, not a slab and a drop");
        require(
                frames.stream().allMatch(frame -> frame.detached() == view.back),
                what + ": the camera should stand " + (view.back ? "back from" : "at")
                        + " the rider's eyes throughout");
        double longest = 0;
        for (int i = 1; i < frames.size(); i++) {
            Vec3 moved = frames.get(i).camera().subtract(frames.get(i - 1).camera());
            require(
                    moved.y <= CAMERA_ROUNDING && moved.horizontalDistance() <= CAMERA_ROUNDING,
                    what + ": the camera should only sink with the pod, but moved " + moved + " in one frame");
            longest = Math.max(
                    longest,
                    frames.get(i).hullFromCamera().distanceTo(frames.get(i - 1).hullFromCamera()));
        }
        String measured = String.format(
                Locale.ROOT,
                "%s: the hull moved up to %.4f blocks from the camera in one frame, the most allowed is %.4f",
                what,
                longest,
                most);
        LOGGER.info(measured);
        if (longest > most) {
            failures.add(measured);
        }
        if (view.back && longest <= AT_EYES_STEP) {
            failures.add(what + ": the hull does not shake at all while it drills");
        }
    }
}
