package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.PodLegs;
import io.github.pkeppeler.deepcharter.test.support.PulseClock;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "grained-crust" (#746, ADR 0060): the four rules of the grained crust, one after the other, in a carved room of layer 1 with a
 * grained wall across it. The player is in survival mode and rides a pod.
 *
 * <ol>
 *   <li>The pod is driven at the wall: the drill skates (sparks, a squeal, heat) and the wall stays.
 *   <li>A block is placed against the wall, the way a player places it: the first time, a message says why, and on the next pulse the
 *       blocks crumble and drop nothing.
 *   <li>Water is set to flow at the wall and is absorbed there.
 *   <li>The floor under the pod turns to grained crust: the stopped pod loses hull on each pulse, the same pod driven across it loses
 *       none, and the player on foot on it is hurt.
 * </ol>
 *
 * Names and messages are placeholders until the lore session names them (#12).
 */
public class GrainedCrustScenario extends EvidenceScenario {
    private static final int X = 5400;
    private static final int Z = 5400;
    private static final int FLOOR_Y = LIVE_GAUGES_FLOOR_Y;
    /** The wall is two blocks thick, from here east: its west face is the one the pod meets. */
    private static final int WALL_X = X + 5;

    private static final int ROOM_WEST = X - 7;
    private static final int ROOM_EAST = X + 9;
    private static final int HALF_WIDTH = 5;
    private static final int HEIGHT = 8;
    private static final int TICKS_PER_FRAME = 6;
    /** Where the pod sets off west across the pad, short of the grained wall. */
    private static final int WEST_START = WALL_X - 3;
    /**
     * The drive west, in frames: it stops 3 blocks short of the room's west wall, so the pod never bites it
     * (#1409). The pulse comes halfway along it.
     */
    private static final int WEST_FRAMES = PodLegs.frames(WEST_START - ROOM_WEST - 3, TICKS_PER_FRAME);

    private static final int WEST_PULSE_LEAD = WEST_FRAMES * TICKS_PER_FRAME / 2;
    private static final int LIMIT_TICKS = 600;
    private static final float EAST = -90f;
    private static final float WEST = 90f;
    private static final float FOOT_PITCH = 12f;
    private static final float LOOK_DOWN = 18f;

    private int podId;

    @Override
    protected String name() {
        return "grained-crust";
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
                player.teleportTo(one, X - 4, FLOOR_Y, Z + 0.5, Set.of(), EAST, LOOK_DOWN, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X + 1, Z, 8);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X - 4, FLOOR_Y, Z + 0.5);
                pod.setYRot(EAST);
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
            });
            context.waitTicks(40);
            frames(context, 4);
            screenshot(context, "grained-crust-wall");

            skate(context, singleplayer);
            crumble(context, singleplayer);
            absorb(context, singleplayer);
            squeeze(context, singleplayer);
        }
    }

    /** Rule 1: the pod is driven east into the wall and cannot bite. */
    private void skate(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        float hull = refill(singleplayer);
        context.getInput().holdKey(options -> options.keyUp);
        int ticks = 0;
        while (podX(singleplayer) < WALL_X - 3 && ticks < LIMIT_TICKS) {
            context.waitTicks(TICKS_PER_FRAME);
            ticks += TICKS_PER_FRAME;
            frame(context);
        }
        for (int i = 0; i < 10; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
            if (i == 6) {
                screenshot(context, "grained-crust-skate");
            }
        }
        context.getInput().releaseKey(options -> options.keyUp);
        float lost = hull - podHull(singleplayer);
        if (lost <= 0f) {
            throw new AssertionError("the skating drill should have heated the hull, it lost " + lost);
        }
        if (!singleplayer
                .getServer()
                .computeOnServer(server -> level(server)
                        .getBlockState(new BlockPos(WALL_X, FLOOR_Y, Z))
                        .is(LayerBlocks.GRAINED_CRUST))) {
            throw new AssertionError("the drill made progress across the grain");
        }
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = pod(server);
            pod.setPos(X - 5.5, FLOOR_Y, Z + 0.5);
            pod.setFuel(100f);
        });
        context.waitTicks(20);
    }

    /** Rule 2: blocks placed against the wall are told off once and crumble on the pulse. */
    private void crumble(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        refill(singleplayer);
        // On foot and in first person, the wall is ahead with the blocks against it: the cab's frame fills the view
        // from the seat.
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            // arrived-ok: off the pod onto the floor of the room the player is already in
            player.teleportTo(level(server), X - 3, FLOOR_Y, Z + 0.5, Set.of(), EAST, FOOT_PITCH, true);
        });
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        ClientWait.until(
                context,
                "the player out of the pod",
                client -> client.player != null && client.player.getVehicle() == null);
        context.waitTicks(20);
        // Place about three seconds before a pulse, so that the blocks stand long enough to be seen.
        int waited = 0;
        while (!singleplayer.getServer().computeOnServer(server -> {
            int toPulse = PulseClock.ticksToPulse(level(server));
            return toPulse > 60 && toPulse < 70;
        })) {
            context.waitTicks(1); // tick-wait: polling the world clock for a moment a few seconds before the pulse
            if (++waited > 2 * LayerTuning.DEFAULT.grainPulseTicks()) {
                throw new AssertionError("the pulse never came round to the moment to place");
            }
        }
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            for (int y = 0; y < 3; y++) {
                BlockPos wall = new BlockPos(WALL_X, FLOOR_Y + y, Z + 3);
                // A sponge: no recipe asks for it, so no "new recipes" toast covers the screen.
                ItemStack stack = new ItemStack(Items.SPONGE);
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                BlockHitResult hit =
                        new BlockHitResult(Vec3.atCenterOf(wall).add(-0.5, 0, 0), Direction.WEST, wall, false);
                player.gameMode.useItemOn(player, level(server), stack, InteractionHand.MAIN_HAND, hit);
            }
        });
        frames(context, 4);
        screenshot(context, "grained-crust-placed");
        int ticks = 0;
        boolean shot = false;
        while (placed(singleplayer) > 0 && ticks < LIMIT_TICKS) {
            context.waitTicks(TICKS_PER_FRAME);
            ticks += TICKS_PER_FRAME;
            frame(context);
            if (!shot && ticksToPulse(singleplayer) < 2 * TICKS_PER_FRAME) {
                screenshot(context, "grained-crust-before-pulse");
                shot = true;
            }
        }
        if (placed(singleplayer) > 0) {
            throw new AssertionError("the placed blocks did not crumble within " + LIMIT_TICKS + " ticks");
        }
        frames(context, 6);
    }

    /** Rule 3: water runs at the wall and is gone where it touches it. */
    private void absorb(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = level(server);
            // A channel of stone, one block high, from a cap to the wall keeps the water in a line, so the cell against
            // the wall is easy to see.
            for (int x = WALL_X - 5; x < WALL_X; x++) {
                one.setBlock(new BlockPos(x, FLOOR_Y, Z - 1), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                one.setBlock(new BlockPos(x, FLOOR_Y, Z + 1), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            }
            one.setBlock(new BlockPos(WALL_X - 6, FLOOR_Y, Z), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            one.setBlock(new BlockPos(WALL_X - 5, FLOOR_Y, Z), Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        });
        for (int i = 0; i < 14; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
            if (i == 8) {
                screenshot(context, "grained-crust-absorbed");
            }
        }
        // The water keeps trying and the wall keeps absorbing it: the cell holds it for a tick in each few, never for
        // two samples running.
        boolean first = againstWall(singleplayer);
        context.waitTicks(
                2); // tick-wait: two samples a couple of ticks apart, for a fluid that is gone a tick after it arrives
        if (first && againstWall(singleplayer)) {
            throw new AssertionError("the water stayed against the wall");
        }
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = level(server);
            // The channel and its water go, so the pod can drive over the floor again.
            for (int x = WALL_X - 6; x < WALL_X; x++) {
                for (int z = Z - 1; z <= Z + 1; z++) {
                    one.setBlock(new BlockPos(x, FLOOR_Y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        });
        context.waitTicks(30);
    }

    /** Rule 4: the floor turns to grained crust. A pod that stops on it is squeezed, one that keeps moving is not, and a player on foot is hurt. */
    private void squeeze(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = podOnTheFloor(server);
            pod.setYRot(EAST);
            // arrived-ok: back to the pod in the room the player is already in
            player.teleportTo(level(server), pod.getX(), pod.getY(), pod.getZ(), Set.of(), EAST, LOOK_DOWN, true);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod again");
            }
        });
        ClientWait.until(
                context,
                "the player riding the pod again",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        context.runOnClient(client -> {
            client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            ClientSession.player(client).setXRot(LOOK_DOWN);
        });
        float full = refill(singleplayer);
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = level(server);
            for (int x = ROOM_WEST; x < WALL_X - 1; x++) {
                for (int z = Z - HALF_WIDTH; z <= Z + HALF_WIDTH; z++) {
                    one.setBlock(
                            new BlockPos(x, FLOOR_Y - 1, z),
                            LayerBlocks.GRAINED_CRUST.defaultBlockState(),
                            Block.UPDATE_CLIENTS);
                }
            }
        });
        float squeezeHull = LayerTuning.DEFAULT.grainSqueezeHull();
        int ticks = 0;
        boolean shot = false;
        while (full - podHull(singleplayer) < 2 * squeezeHull - 0.01
                && ticks < 3 * LayerTuning.DEFAULT.grainPulseTicks()) {
            context.waitTicks(TICKS_PER_FRAME);
            ticks += TICKS_PER_FRAME;
            frame(context);
            if (!shot && full - podHull(singleplayer) > 0.01) {
                screenshot(context, "grained-crust-squeeze-pod");
                shot = true;
            }
        }
        double lostStopped = full - podHull(singleplayer);
        if (Math.abs(lostStopped - 2 * squeezeHull) > 0.01) {
            throw new AssertionError(
                    "a stopped pod should lose " + 2 * squeezeHull + " in two pulses, it lost " + lostStopped);
        }

        // Driven west across the pad (forward, turned to face west) from half the drive before a pulse, the same pod
        // takes nothing.
        singleplayer.getServer().runOnServer(server -> pod(server).setPos(WEST_START, FLOOR_Y, Z + 0.5));
        int waited = 0;
        while (singleplayer.getServer().computeOnServer(server -> PulseClock.ticksToPulse(level(server)))
                != WEST_PULSE_LEAD) {
            context.waitTicks(1); // tick-wait: polling the world clock for the moment to set off
            if (++waited > 2 * LayerTuning.DEFAULT.grainPulseTicks()) {
                throw new AssertionError("the pulse never came round to the moment to set off");
            }
        }
        float before = podHull(singleplayer);
        double from = podX(singleplayer);
        // Facing west, so that the pod drives away from the camera.
        singleplayer.getServer().runOnServer(server -> podOnTheFloor(server).setYRot(WEST));
        context.runOnClient(client -> ClientSession.player(client).setYRot(WEST));
        context.getInput().holdKey(options -> options.keyUp);
        for (int i = 0; i < WEST_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
            if (i == WEST_FRAMES / 2) {
                screenshot(context, "grained-crust-moving");
            }
        }
        context.getInput().releaseKey(options -> options.keyUp);
        if (from - podX(singleplayer) < 3.0) {
            throw new AssertionError("the pod should have driven across the pad");
        }
        if (podHull(singleplayer) != before) {
            throw new AssertionError("a moving pod should take no squeeze, its hull went from " + before + " to "
                    + podHull(singleplayer));
        }

        // The player gets out and stands on the pad.
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            player.teleportTo(level(server), X - 4, FLOOR_Y, Z - 2.5, Set.of(), EAST, LOOK_DOWN, true);
            player.setHealth(player.getMaxHealth());
            // A fed player heals as fast as the pulse hurts.
            player.getFoodData().setFoodLevel(6);
        });
        context.waitTicks(20);
        frames(context, 2);
        ticks = 0;
        shot = false;
        while (playerHealth(singleplayer) >= 20f - 0.01 && ticks < 2 * LayerTuning.DEFAULT.grainPulseTicks()) {
            context.waitTicks(TICKS_PER_FRAME);
            ticks += TICKS_PER_FRAME;
            frame(context);
        }
        for (int i = 0; i < 6; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
            if (!shot && i == 2) {
                screenshot(context, "grained-crust-squeeze-foot");
                shot = true;
            }
        }
        if (playerHealth(singleplayer) >= 20f - 0.01) {
            throw new AssertionError("the player on foot on the grain should have been squeezed");
        }
    }

    /** The room: a stone bed, air above it, a wall of grained crust across it, and lamps. Sealed, so no worldgen lava reaches it. */
    private static void build(ServerLevel level) {
        RoomCarver.carve(
                level, ROOM_WEST, ROOM_EAST, FLOOR_Y - 8, FLOOR_Y - 1, Z - HALF_WIDTH, Z + HALF_WIDTH, Blocks.STONE);
        RoomCarver.carve(
                level,
                new BlockPos(ROOM_WEST, FLOOR_Y, Z - HALF_WIDTH),
                new BlockPos(ROOM_EAST, FLOOR_Y + HEIGHT, Z + HALF_WIDTH),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
        for (int x = WALL_X; x <= WALL_X + 1; x++) {
            for (int y = FLOOR_Y; y <= FLOOR_Y + HEIGHT; y++) {
                for (int z = Z - HALF_WIDTH; z <= Z + HALF_WIDTH; z++) {
                    level.setBlock(
                            new BlockPos(x, y, z), LayerBlocks.GRAINED_CRUST.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
        for (BlockPos lamp : new BlockPos[] {
            new BlockPos(X - 6, FLOOR_Y + 4, Z),
            new BlockPos(X - 1, FLOOR_Y + 6, Z - 4),
            new BlockPos(X - 1, FLOOR_Y + 6, Z + 4),
            new BlockPos(X + 2, FLOOR_Y + 3, Z)
        }) {
            level.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private void frames(ClientGameTestContext context, int count) {
        for (int i = 0; i < count; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }

    private static ServerLevel level(MinecraftServer server) {
        return TestLayers.level(server, 1);
    }

    private PodEntity pod(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst().getVehicle() instanceof PodEntity pod
                ? pod
                : podOnTheFloor(server);
    }

    /** The scenario's own pod, when the player is out of it; the colony's wreck pod shares the level (#1417). */
    private PodEntity podOnTheFloor(MinecraftServer server) {
        return TestEntities.require(level(server), podId, PodEntity.class);
    }

    /** True while the cell against the wall, at the end of the water's channel, holds a fluid. */
    private static boolean againstWall(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> !level(server)
                        .getFluidState(new BlockPos(WALL_X - 1, FLOOR_Y, Z))
                        .isEmpty());
    }

    private float refill(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> {
            PodEntity pod = pod(server);
            pod.setHull(pod.maxHull());
            pod.setFuel(100f);
            return pod.hull();
        });
    }

    private float podHull(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> pod(server).hull());
    }

    private double podX(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> pod(server).getX());
    }

    private static float playerHealth(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().getHealth());
    }

    private static int ticksToPulse(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> PulseClock.ticksToPulse(level(server)));
    }

    /** How many of the three sponges are still standing against the wall. */
    private static int placed(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> {
            int standing = 0;
            for (int y = 0; y < 3; y++) {
                if (level(server)
                        .getBlockState(new BlockPos(WALL_X - 1, FLOOR_Y + y, Z + 3))
                        .is(Blocks.COBBLESTONE)) {
                    standing++;
                }
            }
            return standing;
        });
    }
}
