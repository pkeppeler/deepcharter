package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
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
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for #1972: a rescue tug backed against the end wall of a Mole's bore, two blocks wide and three
 * tall, in the forced chase view. Before, vanilla's camera stopped at the wall a hand's width behind the pilot, and the
 * view was the back of its head. A real client seats its player in a tug in the middle of the bore, with the chase
 * view on as shipped, and the camera stands behind the pilot. The tug backs until its tail is flush with the wall: the
 * camera goes to the pilot's eyes, the pilot is not drawn (the level skips the camera's own entity unless the camera is
 * detached) and the bore ahead is open to the camera, and a still is kept. The tug pulls away again and the camera
 * goes back behind the pilot. Across the move it changes place once each way, with no flicker.
 */
public class TugChaseViewClientTest implements FabricClientGameTest {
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
    /** Ticks the tug waits at the wall and at its start, for the client to bring it to where the server put it. */
    private static final int HELD_TICKS = 20;
    /** How near the pilot's eyes a camera at them stands: their place this frame and this tick differ by float error. */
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
            context.waitTicks(HELD_TICKS); // tick-wait: the camera frames the pilot with the room the bore gives
            Sample start = context.computeOnClient(TugChaseViewClientTest::sample);
            if (!start.detached() || start.room() < PodChase.CHASE_ABOVE) {
                throw new AssertionError("With " + START_GAP + " blocks of bore behind the tug, the chase camera"
                        + " should stand behind the pilot, at least " + PodChase.CHASE_ABOVE + " back: " + start);
            }
            List<Sample> samples = new ArrayList<>(List.of(start));
            double startZ = singleplayer.getServer().computeOnServer(server -> tug.getZ());
            creep(context, singleplayer, tug, -CREEP, samples);
            context.waitTicks(HELD_TICKS); // tick-wait: the tug is held against the wall, as a pilot backing up would
            ClientWait.until(
                    context,
                    "every section in view rendered",
                    client -> client.gui.screen() == null && client.levelRenderer.hasRenderedAllSections());
            context.takeScreenshot("tug-chase-against-wall");
            context.runOnClient(TugChaseViewClientTest::expectTheBoreAhead);
            creep(context, singleplayer, tug, CREEP, samples);
            context.waitTicks(HELD_TICKS); // tick-wait: the tug rests where it started
            Sample back = context.computeOnClient(TugChaseViewClientTest::sample);
            samples.add(back);
            if (!back.detached()) {
                throw new AssertionError("Pulled back to z " + startZ + ", the tug's chase camera should stand behind"
                        + " the pilot again: " + back);
            }
            expectOneChangeEachWay(samples);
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
        BlockPos at = BlockPos.containing(camera.position());
        if (!ClientLight.clientLevel(client).getBlockState(at).isAir()
                && !ClientLight.clientLevel(client).getBlockState(at).is(Blocks.LIGHT)) {
            throw new AssertionError("Backed against the wall, the camera is in "
                    + ClientLight.clientLevel(client).getBlockState(at) + " at " + at);
        }
        Vec3 ahead = camera.position().add(new Vec3(camera.forwardVector()).scale(OPEN_AHEAD));
        HitResult hit = ClientLight.clientLevel(client)
                .clip(new ClipContext(
                        camera.position(), ahead, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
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
