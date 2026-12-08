package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.VoidBelow;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "cavity-scanner" (#1392): a Mole stands on 3 rows of stone over a cave of 10 rows, mid-way down
 * layer 1, an 11-block fall from the last row that lands hard. Before: with a tier 1 scanner the map shows the plane's
 * open space but nothing marks the fall or its depth, and the readout says nothing, as every tier did before #1392.
 * After: the thermal scanner (tier 2) edges the fall under the pod in amber with {@code VOID 11}, and a 2-row gap
 * under the cave's bed, a fall that lands soft, in grey; the readout reads {@code VOID BELOW 11 BLOCKS, -35 HULL:
 * BRAKE}. The pilot then drills through and brakes with the rotor in the fall, and lands with the hull it had: the
 * next landing, the soft gap, shows on the map in grey and puts no line on the readout.
 */
public class CavityScannerScenario extends EvidenceScenario {
    private static final int X = 5300;
    private static final int Z = 5000;
    private static final int FEET_Y = LAYER_ROOM_Y;
    private static final int ROOF_ROWS = 3;
    private static final int AIR_ROWS = 10;
    /** The lowest row of stone the pod bores: the drill breaks through on it. */
    private static final int ROOF_Y = FEET_Y - ROOF_ROWS;

    private static final int RADIUS = 5;
    private static final int TICKS_PER_FRAME = 4;
    private static final int MAX_TICKS = 4000;
    private static final float LOOK_DOWN = 30f;
    private static final float FACING_EAST = -90f;
    /** The rotor holds the pod while it sinks faster than this, in blocks a tick: under the hard landing speed. */
    private static final double BRAKE_ABOVE_SINK = 0.5;

    @Override
    protected String name() {
        return "cavity-scanner";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> build(TestLayers.level(server, 1)));
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, RADIUS);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X + 0.5, FEET_Y, Z + 0.5, Set.of(), FACING_EAST, LOOK_DOWN, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X + 0.5, FEET_Y, Z + 0.5);
                pod.setYRot(FACING_EAST);
                one.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ScannerTuning.DEFAULT.cavityTier() - 1);
                pod.setFuel(100f);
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
            // Founding the charter queued the employer's transmission; it would cover the HUD this scenario shows.
            context.runOnClient(client -> TransmissionOverlay.reset());
            tickFrames(context, 4);
            screenshot(context, "before");

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                ScannerPods.fit(
                        server,
                        player,
                        TestEntities.vehicle(player, PodEntity.class),
                        ScannerTuning.DEFAULT.cavityTier());
            });
            ClientWait.until(
                    context,
                    "the thermal scanner's cavity",
                    client -> client.player != null
                            && client.player.getVehicle() instanceof PodEntity pod
                            && VoidBelow.sensed(pod).isPresent());
            // The map draws what it read at its last rescan.
            context.waitTicks(ScannerTuning.DEFAULT.rescanTicks());
            tickFrames(context, 6);
            screenshot(context, "after");

            // Drill through, and brake with the rotor whenever the pod sinks too fast.
            context.getInput().holdKey(options -> options.keySprint);
            int ticks = 0;
            while (feetY(singleplayer) > ROOF_Y - 0.3 && ticks < MAX_TICKS) {
                context.waitTicks(TICKS_PER_FRAME);
                ticks += TICKS_PER_FRAME;
                frame(context);
            }
            context.getInput().releaseKey(options -> options.keySprint);
            if (feetY(singleplayer) > ROOF_Y - 0.3) {
                throw new AssertionError("The pod should drill through into the cave, it is at " + feetY(singleplayer));
            }
            ticks = 0;
            boolean braking = false;
            while (!landed(singleplayer) && ticks < MAX_TICKS) {
                boolean fast = sinkSpeed(singleplayer) > BRAKE_ABOVE_SINK;
                if (fast != braking) {
                    braking = fast;
                    if (fast) {
                        context.getInput().holdKey(options -> options.keyJump);
                    } else {
                        context.getInput().releaseKey(options -> options.keyJump);
                    }
                }
                context.waitTick();
                ticks++;
                if (ticks % TICKS_PER_FRAME == 0) {
                    frame(context);
                }
            }
            context.getInput().releaseKey(options -> options.keyJump);
            tickFrames(context, 6);
            // The first breach's transmission would cover the plate.
            context.runOnClient(client -> TransmissionOverlay.reset());
            tickFrames(context, 2);
            screenshot(context, "braked");
        }
    }

    private static double feetY(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> TestEntities.vehicle(
                                server.getPlayerList().getPlayers().getFirst())
                        .getY());
    }

    private static double sinkSpeed(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> -TestEntities.vehicle(
                                server.getPlayerList().getPlayers().getFirst())
                        .getDeltaMovement()
                        .y);
    }

    /** Whether the pod stands on the cave's floor. */
    private static boolean landed(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            return pod.onGround() && pod.getY() < ROOF_Y - 1;
        });
    }

    /**
     * Stone through the whole thermal scan round the pod, so no cave of the layer shows on the map, and in it a soft
     * gap, a stone bed, the cave, the stone the pod bores and an open room over it, lit by lamps in the walls.
     */
    private static void build(ServerLevel level) {
        int bed = ROOF_Y - AIR_ROWS - 1;
        ScanArea scan = ScannerTuning.DEFAULT.area(ScannerTuning.DEFAULT.cavityTier());
        RoomCarver.carve(
                level,
                X - scan.halfWidth() - 1,
                X + scan.halfWidth() + 1,
                bed - scan.down(),
                FEET_Y + scan.up() + 1,
                Z - 2,
                Z + 2,
                Blocks.STONE);
        RoomCarver.carve(level, X - RADIUS, X + RADIUS, bed + 1, ROOF_Y - 1, Z - RADIUS, Z + RADIUS, Blocks.AIR);
        RoomCarver.carve(level, X - RADIUS, X + RADIUS, ROOF_Y, FEET_Y - 1, Z - RADIUS, Z + RADIUS, Blocks.STONE);
        RoomCarver.carve(level, X - RADIUS, X + RADIUS, FEET_Y, FEET_Y + 8, Z - RADIUS, Z + RADIUS, Blocks.AIR);
        // A 2-row gap under the bed's 3 rows: a 3-block fall that lands soft, which the map draws in grey.
        RoomCarver.carve(level, X - 2, X + 2, bed - 4, bed - 3, Z - 2, Z + 2, Blocks.AIR);
        for (BlockPos lamp : new BlockPos[] {
            new BlockPos(X + RADIUS, FEET_Y + 3, Z),
            new BlockPos(X - RADIUS, FEET_Y + 3, Z),
            new BlockPos(X, FEET_Y + 3, Z + RADIUS),
            new BlockPos(X, bed, Z),
            new BlockPos(X + RADIUS, bed + 4, Z),
            new BlockPos(X - RADIUS, bed + 4, Z)
        }) {
            level.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), 3);
        }
    }
}
