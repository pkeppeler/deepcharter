package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.LiningKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.LiningStrain.Phase;
import io.github.pkeppeler.deepcharter.pod.LiningStrainTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Optional;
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
 * Evidence scenario "lining-cracks" (#715): a crewed Mole rests in a lined bore of layer 5 with lava behind its east
 * wall. A brick shows a hairline, its crack opens with the warning, it spits lava twice, and the pilot lays it again
 * with the lining key. Then the same from outside the cab.
 */
public class LiningCracksScenario extends EvidenceScenario {
    private static final int LAYER = 5;
    private static final int X = 4500;
    private static final int Z = 4600;
    private static final int FLOOR_Y = TestLayers.worldY(LAYER, 60);
    private static final int RADIUS = 6;
    private static final int ROWS = 7;
    private static final int TICKS_PER_FRAME = 3;
    private static final int MAX_FRAMES = 200;
    private static final float FACING_EAST = -90f;
    private static final float FACING_SOUTH = 0f;
    private static final LiningStrainTuning TUNING = LiningStrainTuning.DEFAULT;

    @Override
    protected String name() {
        return "lining-cracks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel level = TestLayers.level(server, LAYER);
                build(level);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(level, X, FLOOR_Y, Z, Set.of(), FACING_EAST, 0f, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), LAYER, X, Z, RADIUS);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel level = TestLayers.level(server, LAYER);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(X, FLOOR_Y, Z);
                pod.setYRot(FACING_EAST);
                level.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ComponentTrack.LIGHTS, 2);
                pod.setFuel(100f);
                PodLining.modify(pod, state -> LiningStocks.state(0, 12, 0, false, false));
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the pilot seated in the pod",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            look(context, CameraType.FIRST_PERSON, FACING_EAST, 5f);
            // Past the first transmissions, which lie over the view.
            context.waitTicks(400);
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.hud.getChat().clearMessages(false);
                if (ObjectiveHud.shown(client).isPresent()) {
                    ObjectiveHud.toggle();
                }
            });
            crack(context, singleplayer, "cab");
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = pod(server.getPlayerList().getPlayers().getFirst());
                pod.setHull(pod.maxHull());
                open(pod);
                // Side on to the wall, so that the pod does not hide it.
                pod.setYRot(FACING_SOUTH);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), LAYER, X, Z, RADIUS);
            look(context, CameraType.THIRD_PERSON_BACK, FACING_SOUTH, 10f);
            context.waitTicks(20);
            crack(context, singleplayer, "outside");
        }
    }

    private static void look(ClientGameTestContext context, CameraType camera, float turn, float down) {
        context.runOnClient(client -> {
            client.options.setCameraType(camera);
            ClientSession.player(client).setYRot(turn);
            ClientSession.player(client).setXRot(down);
        });
    }

    private void crack(ClientGameTestContext context, TestSingleplayerContext singleplayer, String view) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = pod(server.getPlayerList().getPlayers().getFirst());
            pod.setAttached(
                    LiningStrain.STATE,
                    Versioned.of(new LiningStrain.State(
                            1 - (double) TUNING.lookTicks() / TUNING.limitTicks(LAYER, 0), Optional.empty())));
        });
        frames(context, singleplayer, Phase.HAIRLINE, view + "-hairline", 10);
        frames(context, singleplayer, Phase.WARNING, view + "-warning", 10);
        frames(context, singleplayer, Phase.WEEPING, view + "-spit", 3);
        for (int i = 0; i < 2 * TUNING.spitEvery() / TICKS_PER_FRAME; i++) {
            if (i == 3) {
                screenshot(context, "lining-cracks-" + view + "-spit-late");
            }
            step(context);
        }
        context.getInput().pressKey(LiningKeys.LINE);
        for (int i = 0; i < 16; i++) {
            if (i == 6) {
                screenshot(context, "lining-cracks-" + view + "-relined");
            }
            step(context);
        }
        boolean sound = singleplayer.getServer().computeOnServer(server -> {
            PodEntity pod = pod(server.getPlayerList().getPlayers().getFirst());
            return LiningStrain.sign(pod).map(LiningStrain.Sign::phase).isEmpty()
                    && BlockPos.betweenClosedStream(
                                    new BlockPos(X + 1, FLOOR_Y, Z - 1), new BlockPos(X + 1, FLOOR_Y + ROWS, Z))
                            .noneMatch(
                                    pos -> SlagBrickBlock.isCracked(pod.level().getBlockState(pos)));
        });
        if (!sound) {
            throw new AssertionError("the lining key left a cracked brick");
        }
    }

    /** Records until the crack has come to {@code phase}, and {@code more} frames on, then takes a still. */
    private void frames(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Phase phase, String still, int more) {
        int frames = 0;
        while (!singleplayer
                .getServer()
                .computeOnServer(server -> LiningStrain.sign(
                                pod(server.getPlayerList().getPlayers().getFirst()))
                        .map(LiningStrain.Sign::phase)
                        .equals(Optional.of(phase)))) {
            if (frames++ > MAX_FRAMES) {
                throw new AssertionError("the crack never came to " + phase);
            }
            step(context);
        }
        for (int i = 0; i < more; i++) {
            step(context);
        }
        screenshot(context, "lining-cracks-" + still);
    }

    private void step(ClientGameTestContext context) {
        context.waitTicks(TICKS_PER_FRAME);
        frame(context);
    }

    private static PodEntity pod(ServerPlayer player) {
        return TestEntities.vehicle(player, PodEntity.class);
    }

    /** Opens the bore into a room, but for its east wall, so that the camera sees the pod by the wall. */
    private static void open(PodEntity pod) {
        BlockPos feet = new BlockPos(X, FLOOR_Y, Z);
        RoomCarver.carve(
                (ServerLevel) pod.level(),
                feet.offset(-RADIUS, 0, -RADIUS + 1),
                feet.offset(0, ROWS, RADIUS - 1),
                Blocks.AIR.defaultBlockState());
    }

    /** A bore two wide, lined to the top of a room over it, with lava behind the east wall. */
    private static void build(ServerLevel level) {
        BlockPos feet = new BlockPos(X, FLOOR_Y, Z);
        RoomCarver.carve(
                level,
                feet.offset(-RADIUS, -4, -RADIUS),
                feet.offset(RADIUS, ROWS, RADIUS),
                Blocks.STONE.defaultBlockState());
        RoomCarver.carve(
                level,
                feet.offset(-RADIUS, ROWS + 1, -RADIUS),
                feet.offset(RADIUS, ROWS + 6, RADIUS),
                Blocks.AIR.defaultBlockState());
        RoomCarver.carve(level, feet.offset(-1, 0, -1), feet.offset(0, ROWS, 0), Blocks.AIR.defaultBlockState());
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-2, 0, -2), feet.offset(1, ROWS - 1, 1))) {
            boolean inBore = pos.getX() >= X - 1 && pos.getX() <= X && pos.getZ() >= Z - 1 && pos.getZ() <= Z;
            if (!inBore) {
                level.setBlock(pos, SlagBrick.BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(2, 0, -1), feet.offset(2, 2, 0))) {
            level.setBlock(pos, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }
}
