package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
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
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "loose-charges" (#1644, #1656): in a sealed stone room, a person on foot sets a blasting charge by
 * hand on a wall of Company rock (a right click on its face), the bar says BACK AWAY, the person walks back out of
 * the reach and the charge blows a 2 x 2 hole into the wall. Then the person boards a pod hovering over a slab of
 * Company rock in the floor, drops a blasting charge from the seat, climbs on the rotor, and the charge goes off where
 * it landed, two seconds after it landed, leaving the pod's hull whole.
 */
public class LooseChargesScenario extends EvidenceScenario {
    private static final int X = 5500;
    private static final int Z = 5300;
    private static final int FLOOR_Y = LIVE_GAUGES_FLOOR_Y;
    private static final int TICKS_PER_FRAME = 3;
    private static final int MAX_TICKS = 600;
    /** The wall of Company rock, two slabs thick, at the west end of the room. */
    private static final int WALL_X = X - 4;
    /** Where the person stands to set the charge, and where they back away to: past the reach of the hole. */
    private static final double SET_X = WALL_X + 1.5;

    private static final double CLEAR_X = WALL_X + 7.5;
    /** The cell of Company rock in the floor the pod drops onto, and the rows over the floor the pod hovers. */
    private static final int DROP_X = X + 4;

    private static final int HOVER_ROWS = 2;

    @Override
    protected String name() {
        return "loose-charges";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                RoomCarver.carve(one, X - 11, X + 11, FLOOR_Y - 9, FLOOR_Y + 12, Z - 7, Z + 7, Blocks.STONE);
                RoomCarver.carve(
                        one,
                        new BlockPos(X - 10, FLOOR_Y, Z - 6),
                        new BlockPos(X + 10, FLOOR_Y + 10, Z + 6),
                        Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_ALL);
                for (int z = Z - 3; z <= Z + 3; z++) {
                    for (int y = FLOOR_Y; y < FLOOR_Y + 4; y++) {
                        for (int x = WALL_X - 1; x <= WALL_X; x++) {
                            one.setBlock(new BlockPos(x, y, z), HazardBlocks.COMPANY_ROCK.defaultBlockState(), 3);
                        }
                    }
                }
                for (int dx = 0; dx <= 1; dx++) {
                    for (int dz = 0; dz <= 1; dz++) {
                        one.setBlock(
                                new BlockPos(DROP_X + dx, FLOOR_Y - 1, Z + dz),
                                HazardBlocks.COMPANY_ROCK.defaultBlockState(),
                                3);
                    }
                }
                for (int x = -8; x <= 8; x += 8) {
                    for (int z = -4; z <= 4; z += 4) {
                        one.setBlock(new BlockPos(X + x, FLOOR_Y + 10, Z + z), Blocks.GLOWSTONE.defaultBlockState(), 3);
                    }
                }
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, SET_X, FLOOR_Y, Z + 0.5, Set.of(), Direction.WEST.toYRot(), 10f, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, 13);
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            context.waitTicks(30);
            screenshot(context, "loose-charges-wall-before");

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.getInventory()
                        .setItem(
                                player.getInventory().getSelectedSlot(),
                                new ItemStack(RepairRegistry.item(Consumable.BLASTING_CHARGE)));
                BlockPos struck = new BlockPos(WALL_X, FLOOR_Y, Z);
                Vec3 at = new Vec3(WALL_X + 1.0, FLOOR_Y + 0.5, Z + 0.5);
                if (!player.gameMode
                        .useItemOn(
                                player,
                                player.level(),
                                player.getItemInHand(InteractionHand.MAIN_HAND),
                                InteractionHand.MAIN_HAND,
                                new BlockHitResult(at, Direction.EAST, struck, false))
                        .consumesAction()) {
                    throw new AssertionError("the charge should be set by hand on the wall");
                }
            });
            for (int i = 0; i < 4; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            screenshot(context, "loose-charges-wall-set");
            context.getInput().holdKey(options -> options.keyDown);
            int ticks = 0;
            while (playerX(singleplayer) < CLEAR_X && ticks < MAX_TICKS) {
                context.waitTicks(TICKS_PER_FRAME);
                ticks += TICKS_PER_FRAME;
                frame(context);
            }
            context.getInput().releaseKey(options -> options.keyDown);
            ticks = 0;
            while (!wallOpen(singleplayer) && ticks < MAX_TICKS) {
                context.waitTicks(TICKS_PER_FRAME);
                ticks += TICKS_PER_FRAME;
                frame(context);
            }
            if (!wallOpen(singleplayer)) {
                throw new AssertionError("the charge should have blown a hole into the wall");
            }
            for (int i = 0; i < 8; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            screenshot(context, "loose-charges-wall-blown");

            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(
                        one, DROP_X + 0.5, FLOOR_Y + HOVER_ROWS, Z + 0.5, Set.of(), Direction.WEST.toYRot(), 30f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(DROP_X + 0.5, FLOOR_Y + HOVER_ROWS, Z + 0.5);
                pod.setNoGravity(true);
                one.addFreshEntity(pod);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not board the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the pilot seated in the hovering pod",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                ClientSession.player(client).setXRot(30f);
            });
            context.waitTicks(20);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.getInventory()
                        .setItem(
                                player.getInventory().getSelectedSlot(),
                                new ItemStack(RepairRegistry.item(Consumable.BLASTING_CHARGE)));
                if (!player.gameMode
                        .useItem(
                                player,
                                player.level(),
                                player.getItemInHand(InteractionHand.MAIN_HAND),
                                InteractionHand.MAIN_HAND)
                        .consumesAction()) {
                    throw new AssertionError("the charge should drop from the flying pod");
                }
                TestEntities.vehicle(player).setNoGravity(false);
            });
            // The pilot climbs on the rotor from the moment the charge leaves, as the bar says.
            context.getInput().holdKey(options -> options.keyJump);
            for (int i = 0; i < 4; i++) {
                context.waitTicks(1);
                frame(context);
            }
            screenshot(context, "loose-charges-drop-landed");
            ticks = 0;
            while (!floorOpen(singleplayer) && ticks < MAX_TICKS) {
                context.waitTicks(TICKS_PER_FRAME);
                ticks += TICKS_PER_FRAME;
                frame(context);
            }
            if (!floorOpen(singleplayer)) {
                throw new AssertionError("the dropped charge should have blown the slab where it landed");
            }
            for (int i = 0; i < 6; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            context.getInput().releaseKey(options -> options.keyJump);
            screenshot(context, "loose-charges-drop-blown");
            float hull = singleplayer
                    .getServer()
                    .computeOnServer(server -> TestEntities.vehicle(
                                    server.getPlayerList().getPlayers().getFirst(), PodEntity.class)
                            .hull());
            if (hull < 99f) {
                throw new AssertionError("a pod that climbed clear should keep its hull, it has " + hull);
            }
            // The hole from the side, the pilot out of the seat as a spectator.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                // The pod goes, or it drops into the hole and hides it.
                PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
                player.stopRiding();
                pod.discard();
                player.setGameMode(GameType.SPECTATOR);
                Vec3 eye = new Vec3(DROP_X + 4.5, FLOOR_Y + 3.5, Z + 4.5);
                Vec3 hole = new Vec3(DROP_X + 1.0, FLOOR_Y - 2.0, Z + 1.0);
                Aim aim = Aim.from(eye, hole);
                player.teleportTo(
                        player.level(),
                        eye.x,
                        eye.y - player.getEyeHeight(),
                        eye.z,
                        Set.of(),
                        aim.yaw(),
                        aim.pitch(),
                        true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            for (int i = 0; i < 10; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            screenshot(context, "loose-charges-drop-hole");
        }
    }

    private static double playerX(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().getX());
    }

    /** Whether the 2 x 2 hole the charge opens upward from the struck block is clear through both slabs. */
    private static boolean wallOpen(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            for (int x = WALL_X - 1; x <= WALL_X; x++) {
                for (int y = FLOOR_Y; y <= FLOOR_Y + 1; y++) {
                    for (int z = Z; z <= Z + 1; z++) {
                        if (!one.getBlockState(new BlockPos(x, y, z)).isAir()) {
                            return false;
                        }
                    }
                }
            }
            return true;
        });
    }

    private static boolean floorOpen(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> TestLayers.level(server, 1)
                        .getBlockState(new BlockPos(DROP_X, FLOOR_Y - 1, Z))
                        .isAir());
    }
}
