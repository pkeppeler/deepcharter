package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.CameraEntityDrawn;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #1972: a rescue tug backed against the end wall of a Mole's bore, two blocks wide and three
 * tall, in the forced chase view. Before, vanilla's camera stopped at the wall a hand's width behind the pilot, and the
 * view was the back of its head. A real client seats its player in a tug in the middle of the bore, with the chase
 * view on as shipped, and the camera stands behind the pilot, who is drawn. The tug backs until its tail is flush with
 * the wall: the camera goes to the pilot's eyes, the level draws no pilot on the frame (read from the entities the
 * renderer extracted) and the bore ahead is open to the camera, and a still is kept. The tug pulls away again and the
 * camera goes back behind the pilot. Across the move it changes place once each way, with no flicker. In the middle of
 * the bore and against the wall, the view also sweeps a full circle: a side wall a block from the pilot cuts the
 * camera to the eyes too, once for each wall the view crosses at most, never flickering at one angle.
 */
public class TugChaseViewClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("TugChaseViewClientTest");
    private static final int FEET_Y = TestLayers.worldY(1, 10);
    /** The bore's first column and row: {@link #BORE_WIDTH} wide from here east, {@link #BORE_LENGTH} long south. */
    private static final int BORE_LOW = -1;
    /** A Mole's bore: two blocks wide and three tall. */
    private static final int BORE_WIDTH = 2;

    private static final int BORE_ROWS = 3;
    private static final int BORE_LENGTH = 9;
    private static final int LAMP_LEVEL = 13;
    /** How far the tug's tail starts from the end wall: the chase view has its room. */
    private static final double START_GAP = 3.5;
    /** How far the tug backs each tick: slow, so a camera that flickered between its two places would do it here. */
    private static final double CREEP = 0.05;
    /** Ticks of creep each way: {@link #START_GAP} at {@link #CREEP} a tick. */
    private static final int CREEP_TICKS = 70;
    /** Ticks in a row the camera must hold its place before it counts as still: the client has caught up the tug. */
    private static final int STILL_TICKS = 5;
    /** How far the camera may move in a tick and still count as still. */
    private static final double STILL = 1e-4;
    /** Degrees the view turns each tick of the yaw sweep: a full turn in 60 ticks, a quick mouse sweep. */
    private static final float SWEEP_STEP = 6f;
    /** In the middle of the bore, the view sweeping round crosses the two side walls close beside the pilot. */
    private static final int SIDE_WALLS = 2;
    /** Backed against the end, the side walls and the end wall join, but count each as one crossing at most. */
    private static final int WALLS_AT_THE_END = 3;
    /** How near the pilot's eyes a camera at them stands: their place this frame and this tick differ by rounding. */
    private static final double AT_EYES = 0.05;
    /** How far ahead of the pilot's eyes the bore must be open to the camera: past the tug's nose, short of the end. */
    private static final double OPEN_AHEAD = 4;
    /** Facing south, as the tug does: its tail, and the camera behind the pilot, to the end wall. */
    private static final float SOUTH = 0f;

    private static final float LOOK_DOWN = 10f;

    /** The camera on one tick of the move: where the tug was, whether the camera stood back, and how far. */
    private record Sample(double tugZ, boolean detached, double room) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        PodChase.setAutomatic(true);
        // Put back the view this test found: the next class in this client JVM renders from it.
        CameraType original = context.computeOnClient(client -> client.options.getCameraType());
        PodEntity[] made = {null};
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the world settles before the bore is carved
            singleplayer.getServer().runOnServer(server -> carveBore(TestLayers.level(server, 1)));
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, BORE_LENGTH / 2, BORE_LENGTH);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(TestLayers.level(server, 1), 0, FEET_Y, BORE_LENGTH / 2.0, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                PodEntity tug = TestEntities.create(PodRegistry.TUG, one);
                tug.setPos(BORE_LOW + BORE_WIDTH / 2.0, FEET_Y, flush(tug) + START_GAP);
                tug.setYRot(SOUTH);
                tug.setNoGravity(true);
                one.addFreshEntity(tug);
                if (!server.getPlayerList().getPlayers().getFirst().startRiding(tug)) {
                    throw new AssertionError("the player could not board the tug");
                }
                made[0] = tug;
            });
            PodEntity tug = made[0];
            ClientWait.until(
                    context,
                    "the pilot seated in the tug in layer 1, in the chase view",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity
                            && TestLayers.clientIsIn(client, 1)
                            && client.gui.screen() == null
                            && client.options.getCameraType() == CameraType.THIRD_PERSON_BACK);
            context.runOnClient(client -> {
                ClientSession.player(client).setYRot(SOUTH);
                ClientSession.player(client).setXRot(LOOK_DOWN);
                client.gui.toastManager().clear();
            });
            cameraStill(
                    context,
                    "the chase camera still behind the pilot, at least " + PodChase.CHASE_ABOVE + " back, with "
                            + START_GAP + " blocks of bore behind the tug",
                    sample -> sample.detached() && sample.room() >= PodChase.CHASE_ABOVE);
            Sample start = context.computeOnClient(TugChaseViewClientTest::sample);
            expectThePilotDrawn(context, true);
            List<Sample> sweep = sweep(context);
            expectBoundedCuts("in the middle of the bore", sweep, SIDE_WALLS);
            List<Sample> samples = new ArrayList<>(List.of(start));
            double startZ = singleplayer.getServer().computeOnServer(server -> tug.getZ());
            creep(context, singleplayer, tug, -CREEP, samples);
            cameraStill(context, "the camera still with the tug against the wall", sample -> true);
            ClientWait.until(
                    context,
                    "every section in view rendered",
                    client -> client.gui.screen() == null && client.levelRenderer.hasRenderedAllSections());
            context.takeScreenshot("tug-chase-against-wall");
            context.runOnClient(TugChaseViewClientTest::expectTheBoreAhead);
            expectThePilotDrawn(context, false);
            List<Sample> sweepAtWall = sweep(context);
            expectBoundedCuts("backed against the end wall", sweepAtWall, WALLS_AT_THE_END);
            context.runOnClient(client -> {
                ClientSession.player(client).setYRot(SOUTH);
                ClientSession.player(client).yRotO = SOUTH;
            });
            creep(context, singleplayer, tug, CREEP, samples);
            cameraStill(context, "the camera still with the tug back where it started", sample -> true);
            Sample back = context.computeOnClient(TugChaseViewClientTest::sample);
            samples.add(back);
            if (!back.detached()) {
                throw new AssertionError("Pulled back to z " + startZ + ", the tug's chase camera should stand behind"
                        + " the pilot again: " + back);
            }
            expectOneChangeEachWay(samples);
            LOGGER.info(
                    "Yaw sweep cuts into the eyes: {} in the middle of the bore, {} backed against the end wall",
                    cutsIn(sweep),
                    cutsIn(sweepAtWall));
        } finally {
            context.runOnClient(client -> client.options.setCameraType(original));
            PodChase.setAutomatic(false);
        }
    }

    /** A stone bore at {@link #BORE_LOW}, walled one block thick, with lamps along its roof. */
    private static void carveBore(ServerLevel one) {
        int east = BORE_LOW + BORE_WIDTH - 1;
        int south = BORE_LOW + BORE_LENGTH - 1;
        RoomCarver.carve(
                one, BORE_LOW - 1, east + 1, FEET_Y - 1, FEET_Y + BORE_ROWS, BORE_LOW - 1, south + 1, Blocks.STONE);
        RoomCarver.carve(one, BORE_LOW, east, FEET_Y, FEET_Y + BORE_ROWS - 1, BORE_LOW, south, Blocks.AIR);
        // The campaign type has no ambient light of its own (a layer's dark is its biome's), so the bore carries
        // lamps to be seen by. A light block has no shape, so the camera and the pilot's eyes pass through it.
        int roof = FEET_Y + BORE_ROWS - 1;
        for (BlockPos lamp : BlockPos.betweenClosed(BORE_LOW, roof, BORE_LOW, east, roof, south)) {
            one.setBlock(
                    lamp, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LAMP_LEVEL), Block.UPDATE_ALL);
        }
    }

    /** Where the tug's middle is when its tail is flush with the end wall. */
    private static double flush(PodEntity tug) {
        return BORE_LOW + tug.getBbWidth() / 2;
    }

    /** The server moves {@code tug} by {@code step} along z each tick for {@link #CREEP_TICKS}, sampled each tick. */
    private static void creep(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PodEntity tug,
            double step,
            List<Sample> samples) {
        for (int i = 0; i < CREEP_TICKS; i++) {
            singleplayer.getServer().runOnServer(server -> tug.setPos(tug.getX(), tug.getY(), tug.getZ() + step));
            context.waitTick(); // tick-wait: one step of the creep each tick
            samples.add(context.computeOnClient(TugChaseViewClientTest::sample));
        }
    }

    /**
     * Waits until the camera has held its place for {@link #STILL_TICKS} ticks in a row and {@code holds} is true of
     * it, so a slow client is not sampled while it still glides its tug to the server's last move.
     */
    private static void cameraStill(ClientGameTestContext context, String what, Predicate<Sample> holds) {
        Vec3[] last = {null};
        int[] still = {0};
        ClientWait.until(
                context,
                what,
                client -> {
                    Vec3 at = camera(client).position();
                    still[0] = last[0] != null && at.distanceTo(last[0]) <= STILL ? still[0] + 1 : 0;
                    last[0] = at;
                    return still[0] >= STILL_TICKS && holds.test(sample(client));
                },
                client -> sample(client) + ", still for " + still[0] + " ticks");
    }

    /**
     * Turns the view a full circle, {@link #SWEEP_STEP} a tick, with the tug standing where it is, sampling the camera
     * each tick, and ends facing where it began.
     */
    private static List<Sample> sweep(ClientGameTestContext context) {
        List<Sample> samples = new ArrayList<>();
        float from =
                context.computeOnClient(client -> ClientSession.player(client).getYRot());
        for (int i = 1; i * SWEEP_STEP <= 360f; i++) {
            float yaw = from + i * SWEEP_STEP;
            context.runOnClient(client -> ClientSession.player(client).setYRot(yaw));
            context.waitTick(); // tick-wait: one step of the sweep each tick
            samples.add(context.computeOnClient(TugChaseViewClientTest::sample));
        }
        return samples;
    }

    /** How many times across {@code samples} the camera went from behind the pilot to its eyes. */
    private static int cutsIn(List<Sample> samples) {
        int cuts = 0;
        for (int i = 1; i < samples.size(); i++) {
            if (samples.get(i - 1).detached() && !samples.get(i).detached()) {
                cuts++;
            }
        }
        return cuts;
    }

    /**
     * Across a sweep {@code where}, the camera goes to the eyes at most once for each of the {@code walls} the view
     * crosses: a flicker at one angle would cut in many times. In the middle of the bore it does go to the eyes, since
     * a side wall stands about a block from the pilot.
     */
    private static void expectBoundedCuts(String where, List<Sample> samples, int walls) {
        int cuts = cutsIn(samples);
        if (cuts > walls || (walls == SIDE_WALLS && cuts == 0)) {
            throw new AssertionError("Sweeping the view round " + where + ", the chase camera cut to the pilot's eyes "
                    + cuts + " times, for " + walls + " walls in reach: " + samples);
        }
    }

    /**
     * Whether the level draws the pilot, or leaves the pilot out, as {@code drawn} says, on {@link #STILL_TICKS} frames
     * in a row, read from the entities the renderer extracted for each: in the chase view it draws the pilot, and with
     * the camera at the eyes it must not, or the pilot's head fills the view. The level draws an entity only once its
     * section is compiled and visible, so the frames are judged from then: an earlier one says nothing either way
     * (#2338).
     */
    private static void expectThePilotDrawn(ClientGameTestContext context, boolean drawn) {
        ClientWait.until(
                context,
                "every section in view and the pilot's own rendered",
                client -> client.levelRenderer.hasRenderedAllSections()
                        && client.levelRenderer.isSectionCompiledAndVisible(
                                ClientSession.player(client).blockPosition(),
                                Util.toMillis(
                                        client.options.chunkSectionFadeInTime().get())));
        CameraEntityDrawn.arm();
        try {
            ClientWait.until(context, "a frame extracted", client -> CameraEntityDrawn.lastFrame() != null);
            for (int frame = 0; frame < STILL_TICKS; frame++) {
                if (!Boolean.valueOf(drawn).equals(CameraEntityDrawn.lastFrame())) {
                    String camera = context.computeOnClient(client -> String.format(
                            Locale.ROOT,
                            "%.3f from its eyes (detached: %s)",
                            camera(client)
                                    .position()
                                    .distanceTo(ClientSession.player(client).getEyePosition()),
                            camera(client).isDetached()));
                    throw new AssertionError("The level " + (drawn ? "did not draw" : "drew") + " the pilot on frame "
                            + (frame + 1) + " of " + STILL_TICKS + ", with the camera " + camera);
                }
                context.waitTicks(1); // tick-wait: one frame a tick, each judged
            }
        } finally {
            CameraEntityDrawn.disarm();
        }
    }

    private static Camera camera(Minecraft client) {
        return client.gameRenderer.mainCamera();
    }

    private static Sample sample(Minecraft client) {
        var player = ClientSession.player(client);
        if (!(player.getVehicle() instanceof PodEntity tug)) {
            throw new AssertionError("The pilot left the tug: " + ClientWait.describe(client));
        }
        Camera camera = camera(client);
        return new Sample(tug.getZ(), camera.isDetached(), camera.position().distanceTo(player.getEyePosition()));
    }

    /**
     * Against the wall, the camera is at the pilot's eyes and not detached, so the pilot is not drawn over the view; it
     * is in the open, and looks down the bore with nothing in the way past the tug's nose.
     */
    private static void expectTheBoreAhead(Minecraft client) {
        var player = ClientSession.player(client);
        Camera camera = camera(client);
        Vec3 eyes = player.getEyePosition();
        if (camera.isDetached() || camera.position().distanceTo(eyes) > AT_EYES) {
            throw new AssertionError(String.format(
                    Locale.ROOT,
                    "Backed against the wall, the chase camera stands %.3f from the pilot's eyes (detached: %s): the"
                            + " view is the back of the pilot's head",
                    camera.position().distanceTo(eyes),
                    camera.isDetached()));
        }
        ClientLevel level = ClientLight.clientLevel(client);
        BlockPos at = BlockPos.containing(camera.position());
        if (!level.getBlockState(at).isAir() && !level.getBlockState(at).is(Blocks.LIGHT)) {
            throw new AssertionError(
                    "Backed against the wall, the camera is in " + level.getBlockState(at) + " at " + at);
        }
        Vec3 ahead = camera.position().add(new Vec3(camera.forwardVector()).scale(OPEN_AHEAD));
        HitResult hit = level.clip(
                new ClipContext(camera.position(), ahead, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.MISS) {
            throw new AssertionError("Backed against the wall, the camera's view down the bore is blocked "
                    + camera.position().distanceTo(hit.getLocation()) + " ahead at " + hit.getLocation());
        }
    }

    /** Back to the wall and away, the camera goes to the eyes once and back once, never flickering between the two. */
    private static void expectOneChangeEachWay(List<Sample> samples) {
        int changes = 0;
        for (int i = 1; i < samples.size(); i++) {
            if (samples.get(i).detached() != samples.get(i - 1).detached()) {
                changes++;
            }
        }
        if (changes != 2) {
            throw new AssertionError("Back to the wall and away, the chase camera changed place " + changes
                    + " times, not once each" + " way: " + samples);
        }
    }
}
