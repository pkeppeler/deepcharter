package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodWaterTuning;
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
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "pod-under-water" (#2163): a seated pod in a sealed stone room lit by two lamps, first dry (before), then with
 * the room flooded: the cab is sealed, the pilot's air bar stays full and the readout says WATER DRAG (after). Then the hull drops
 * under the leak share and the readout says the cab leaks and what fixes it, while the air bar runs down.
 */
public class PodUnderWaterScenario extends EvidenceScenario {
    private static final int X = 5460;
    private static final int Z = 5000;
    private static final int FLOOR_Y = LIVE_GAUGES_FLOOR_Y + 20;
    private static final int TICKS_PER_FRAME = 4;
    private static final float LOOK_DOWN = 12f;

    @Override
    protected String name() {
        return "pod-under-water";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                RoomCarver.carve(one, X - 6, X + 6, FLOOR_Y - 1, FLOOR_Y + 11, Z - 6, Z + 6, Blocks.STONE);
                RoomCarver.carve(
                        one,
                        new BlockPos(X - 5, FLOOR_Y, Z - 5),
                        new BlockPos(X + 5, FLOOR_Y + 10, Z + 5),
                        Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_ALL);
                for (BlockPos lamp :
                        new BlockPos[] {new BlockPos(X + 5, FLOOR_Y + 7, Z), new BlockPos(X - 5, FLOOR_Y + 7, Z)}) {
                    one.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), 3);
                }
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, 6);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X, FLOOR_Y, Z, Set.of(), 0, LOOK_DOWN, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X, FLOOR_Y, Z);
                one.addFreshEntity(pod);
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
            show(context, singleplayer);
        }
    }

    /** The dry pod, the flood and the sealed cab, then the leak, with the HUD shown so its lines and the air bar read. */
    private void show(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.runOnClient(client -> {
            client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            ClientSession.player(client).setXRot(LOOK_DOWN);
        });
        context.waitTicks(30);
        frames(context, 6);
        screenshot(context, "pod-under-water-before");

        // The flood: still water up to the ceiling, told to clients only, as worldgen places it with no fluid tick.
        singleplayer
                .getServer()
                .runOnServer(server -> RoomCarver.carve(
                        TestLayers.level(server, 1),
                        new BlockPos(X - 4, FLOOR_Y, Z - 4),
                        new BlockPos(X + 4, FLOOR_Y + 10, Z + 4),
                        Blocks.WATER.defaultBlockState()));
        ClientWait.until(
                context,
                "the pod in water",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && pod.isInWater()
                        && client.player.isUnderWater());
        frames(context, 30);
        screenshot(context, "pod-under-water-sealed");

        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            pod.setHull(pod.maxHull() * PodWaterTuning.DEFAULT.leakHullShare() - 1f);
        });
        frames(context, 40);
        screenshot(context, "pod-under-water-leaking");
    }

    private void frames(ClientGameTestContext context, int count) {
        for (int i = 0; i < count; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
