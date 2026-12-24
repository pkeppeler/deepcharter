package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pad.TestPads;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene.Scene;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "outpost-badger" for #2355: the real player stands on foot in the south-west corner of a layer 1
 * outpost while a crewmate's Badger comes down its shaft through the hatch, lands on the floor, drills on through it
 * with sprint alone and leaves its hole, which the player then walks up to. The last stills are a Mole's pilot on the
 * band, at a pad plate and at the wall, told each time why the drill stops.
 */
public class OutpostBadgerScenario extends EvidenceScenario {
    private static final Input SPRINT = new Input(false, false, false, false, false, false, true);
    private static final int TICKS_PER_FRAME = 6;
    private static final int MAX_TICKS = 600;
    private static final float NORTH_EAST = -135f;
    private static final float WEST = 90f;

    @Override
    protected String name() {
        return "outpost-badger";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            Scene scene = singleplayer.getServer().computeOnServer(OutpostScene::stage);
            BlockPos floor = scene.floor();
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                RoomCarver.carve(one, floor.offset(-1, 1, -1), floor.offset(2, 14, 2), Blocks.AIR.defaultBlockState());
                RoomCarver.carvePocketBelow(
                        one, 1, floor.getX() - 5, floor.getX() + 5, floor.getZ() - 5, floor.getZ() + 5);
                OutpostScene.build(server, scene);
                OutpostScene.standIn(server, scene, -2.7, 3.7, NORTH_EAST, 22f);
            });
            ClientWait.until(
                    context,
                    "the player in the built hall",
                    client -> client.player != null
                            && TestLayers.clientIsIn(client, 1)
                            && client.level != null
                            && !client.level.getBlockState(scene.pump()).isAir());
            ClientWait.arrived(context, singleplayer.getServer());
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, floor.getX(), floor.getZ(), 8);
            context.waitTicks(20);
            context.runOnClient(client -> TransmissionOverlay.reset());
            frame(context);

            MockPlayer[] pilot = {null};
            PodEntity[] badger = {null};
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                // Square in the shaft, which is 4 wide and so has no middle block.
                Vec3 at = Vec3.atLowerCornerOf(floor).add(1, 8, 1);
                pilot[0] = MockPlayers.join(server, "BadgerPilot", one, at, 0f);
                badger[0] = TestEntities.create(PodRegistry.BADGER, one);
                badger[0].setPos(at);
                one.addFreshEntity(badger[0]);
                badger[0].setFuel(100f);
                if (!pilot[0].player().startRiding(badger[0])) {
                    throw new AssertionError("the pilot could not board the Badger");
                }
            });
            drive(context, singleplayer, badger, floor.getY(), 1.01, true);
            context.waitTicks(10);
            still(context, "outpost-badger-1-landed");
            singleplayer.getServer().runOnServer(server -> pilot[0].setInput(SPRINT));
            drive(context, singleplayer, badger, floor.getY(), 0.01, false);
            still(context, "outpost-badger-2-going-through");
            drive(context, singleplayer, badger, floor.getY(), -4, false);
            singleplayer.getServer().runOnServer(server -> {
                pilot[0].releaseInput();
                badger[0].discard();
            });
            context.waitTicks(20);
            still(context, "outpost-badger-3-hole-from-the-corner");
            singleplayer.getServer().runOnServer(server -> OutpostScene.standIn(server, scene, 0.5, 4.2, 180f, 48f));
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(20);
            still(context, "outpost-badger-4-hole-at-its-edge");

            // A Badger that comes by pad beside the open hole: no spot has floor under all of it.
            PodEntity[] arrived = {null};
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                PodEntity pod = TestEntities.create(PodRegistry.BADGER, one);
                BlockPos plate = floor.offset(-3, 1, 0);
                one.setBlock(plate, PadRegistry.PLATE.defaultBlockState(), 3);
                pod.setPos(OutpostData.get(server)
                        .enclosing(one.dimension(), plate)
                        .flatMap(hall -> TestPads.arrival(one, pod, plate, hall))
                        .orElseThrow());
                one.addFreshEntity(pod);
                arrived[0] = pod;
                OutpostScene.standIn(server, scene, 4.5, 3.3, 112f, 24f);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(40);
            still(context, "outpost-badger-8-arrived-by-pad");
            singleplayer.getServer().runOnServer(server -> {
                arrived[0].discard();
                TestLayers.level(server, 1).removeBlock(floor.offset(-3, 1, 0), false);
            });

            // A Mole half on the band beside the hole: refused, as before, and now told where the drill goes.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity mole = OutpostScene.parkPod(server, scene, -2.0, 0.0, 100f);
                if (!server.getPlayerList().getPlayers().getFirst().startRiding(mole)) {
                    throw new AssertionError("the player could not board the Mole");
                }
            });
            ClientWait.until(
                    context,
                    "the player seated in the Mole",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                ClientSession.player(client).setXRot(35f);
            });
            context.getInput().holdKey(options -> options.keySprint);
            context.waitTicks(60);
            context.runOnClient(client -> TransmissionOverlay.reset());
            still(context, "outpost-badger-5-refusal-says-why");
            context.getInput().releaseKey(options -> options.keySprint);

            // West: a rock with a pad plate beside it across the bore, and then, with both gone, the wall.
            BlockPos rock = floor.offset(-4, 1, -1);
            BlockPos plate = floor.offset(-4, 1, 0);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                one.setBlock(rock, Blocks.STONE.defaultBlockState(), 3);
                one.setBlock(plate, PadRegistry.PLATE.defaultBlockState(), 3);
                TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class)
                        .setYRot(WEST);
            });
            context.runOnClient(client -> ClientSession.player(client).setYRot(WEST));
            context.getInput().holdKey(options -> options.keyUp);
            context.waitTicks(80);
            context.runOnClient(client -> TransmissionOverlay.reset());
            still(context, "outpost-badger-6-plate-in-the-way");
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                one.removeBlock(rock, false);
                one.removeBlock(plate, false);
            });
            context.waitTicks(100);
            context.runOnClient(client -> TransmissionOverlay.reset());
            still(context, "outpost-badger-7-wall");
            context.getInput().releaseKey(options -> options.keyUp);
        }
    }

    /** Records until the Badger's feet are {@code height} over {@code floorY} or lower, and on the ground if asked. */
    private void drive(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PodEntity[] badger,
            int floorY,
            double height,
            boolean landed) {
        for (int ticks = 0; ticks < MAX_TICKS; ticks += TICKS_PER_FRAME) {
            boolean there = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> badger[0].getY() - floorY <= height && (!landed || badger[0].onGround()));
            if (there) {
                return;
            }
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        String where = singleplayer
                .getServer()
                .computeOnServer(server -> badger[0].position() + ", moving "
                        + badger[0].getDeltaMovement() + ", on ground " + badger[0].onGround() + ", hull "
                        + badger[0].hull()
                        + ", ridden by " + badger[0].getPassengers() + ", age " + badger[0].tickCount);
        throw new AssertionError("the Badger did not get to " + height + " over the floor: it is at " + where);
    }
}
