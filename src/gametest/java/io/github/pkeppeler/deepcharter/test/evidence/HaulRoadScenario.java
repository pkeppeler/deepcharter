package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.Comparator;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The Haul Road (#2200), in a natural world at night as a player meets it, with no night vision: stills from the road
 * head with the town on the horizon, at the contract terminal, the hauler, the motor pool and the old shaft, then a
 * signed-on player walking from the head toward town while the lamps come on ahead of them.
 */
public class HaulRoadScenario extends EvidenceScenario {
    private static final double EYE = 1.62;
    private static final float EAST = -90f;
    /** Ticks a still waits after the camera arrives, for the software renderer to draw the chunks. */
    private static final int SETTLE_TICKS = 60;

    /** Ticks a still of the handover waits: the chunks a step brings in are few. */
    private static final int HANDOVER_TICKS = 20;

    private static final int WALK_FRAMES = 160;
    private static final int TICKS_PER_FRAME = 4;

    @Override
    protected String name() {
        return "haul-road";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        HaulRoadPins.built = true;
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            awaitWorld(context);
            EvidenceWorld.pin(context, singleplayer);
            HaulRoad road = singleplayer
                    .getServer()
                    .computeOnServer(server ->
                            HaulRoad.of(server).orElseThrow(() -> new AssertionError("there is no Haul Road")));
            ColonySite.Placed colony = singleplayer
                    .getServer()
                    .computeOnServer(server -> Colony.placed(server).orElseThrow());
            // What a new player sees first, before anyone has signed on and lit a lamp.
            asCamera(context, singleplayer, () -> firstSight(context, singleplayer, road, colony));
            walk(context, singleplayer, road);
            asCamera(context, singleplayer, () -> stops(context, singleplayer, road, colony));
        } finally {
            HaulRoadPins.built = false;
        }
    }

    /** Runs {@code shots} with the player as a camera: a spectator, with no hands or HUD in the picture. */
    private static void asCamera(ClientGameTestContext context, TestSingleplayerContext singleplayer, Runnable shots) {
        singleplayer.getServer().runOnServer(server -> player(server).setGameMode(GameType.SPECTATOR));
        EvidencePins.handsHidden = true;
        try {
            ClientChecks.withHudHidden(context, shots);
        } finally {
            EvidencePins.reset();
        }
    }

    private void firstSight(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            HaulRoad road,
            ColonySite.Placed colony) {
        Vec3 spot = Vec3.atBottomCenterOf(road.spawnSpots().getFirst().pos());
        shot(context, singleplayer, spot.add(0, EYE, 0), spot.add(100, EYE + 1.5, 0), "spawn-spot");
        Vec3 hauler = Vec3.atBottomCenterOf(road.hauler().pos());
        shot(context, singleplayer, hauler.add(-30, 2.2, -3), hauler.add(0, 1.5, 1), "hauler-from-30");
        horizon(context, singleplayer, road, colony);
        handover(context, singleplayer, road, colony);
    }

    private void stops(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            HaulRoad road,
            ColonySite.Placed colony) {
        // The road's lamps as a player who has walked up to each stop finds them.
        singleplayer.getServer().runOnServer(server -> lightAll(server.overworld(), road));
        Vec3 head = Vec3.atBottomCenterOf(road.roadHead().pos());
        shot(context, singleplayer, head.add(5, 2.6, 2), head.add(-3, 1, -6), "road-head-shelter");
        Vec3 terminal = Vec3.atCenterOf(road.terminal().pos());
        shot(context, singleplayer, terminal.add(-7, 1.6, 3), terminal.add(4, 1.5, -1), "terminal-and-signs");
        int padWest = colony.center().getX() - ColonyTuning.DEFAULT.padSize() / 2;
        // The post the lantern and the lunch lie under: the north verge's nearest to the middle of the first walk.
        BlockPos post = road.lamps().stream()
                .filter(lamp -> lamp.getZ() < road.roadHead().pos().getZ())
                .min(Comparator.comparingInt(lamp -> Math.abs(lamp.getX() - (padWest - 670))))
                .orElseThrow();
        Vec3 dropped = Vec3.atBottomCenterOf(post.atY(road.roadHead().pos().getY()));
        shot(context, singleplayer, dropped.add(-5, 2.6, 4), dropped.add(-1, 0.2, 0), "dropped-lantern");
        Vec3 tracks = new Vec3(padWest - 445, head.y, head.z);
        shot(context, singleplayer, tracks.add(12, 6, 5), tracks.add(-4, 0, -5), "tyre-tracks");
        Vec3 hauler = Vec3.atBottomCenterOf(road.hauler().pos());
        shot(context, singleplayer, hauler.add(-7, 3.2, -9), hauler.add(0, 1, 3), "hauler");
        shot(context, singleplayer, hauler.add(2, 2.2, -3.5), hauler.add(0, 0.3, 0), "hauler-toolbox");
        Vec3 stall = Vec3.atBottomCenterOf(road.stalls().getFirst().pos());
        shot(context, singleplayer, stall.add(-9, 4.5, 14), stall.add(12, 0, 0), "motor-pool");
        shot(context, singleplayer, stall.add(34, 3.2, 14), stall.add(33, 0.8, 8), "lunch-table");
        Vec3 shaft = Vec3.atBottomCenterOf(road.shaft());
        shot(context, singleplayer, shaft.add(-8, 4, -9), shaft.add(1, -1, 2), "old-shaft");
        shot(context, singleplayer, shaft.add(0.5, 3.5, -2.5), shaft.add(0.5, -4, 1.5), "old-shaft-down");
    }

    /** The far drawing giving way to the town's own blocks: a still every few blocks in from 220 to the gate. */
    private void handover(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            HaulRoad road,
            ColonySite.Placed colony) {
        Vec3 centre = Vec3.atBottomCenterOf(colony.center()).add(0, 1, 0);
        double z = road.roadHead().pos().getZ() + 0.5;
        for (int blocks = 220; blocks >= 40; blocks -= 4) {
            Vec3 eye = new Vec3(centre.x - blocks, centre.y + EYE, z);
            teleportLooking(singleplayer, eye.subtract(0, EYE, 0), eye, eye.add(blocks, 9, centre.z - z));
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(HANDOVER_TICKS);
            screenshot(context, "handover-%03d".formatted(220 - blocks));
        }
    }

    /** The town from along the road, by the blocks from it, and from a spawn spot at short render distances. */
    private void horizon(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            HaulRoad road,
            ColonySite.Placed colony) {
        Vec3 centre = Vec3.atBottomCenterOf(colony.center()).add(0, 1, 0);
        Vec3 spot = Vec3.atBottomCenterOf(road.spawnSpots().getFirst().pos());
        for (int blocks : new int[] {800, 560, 330, 120}) {
            Vec3 eye = new Vec3(centre.x - blocks, centre.y + EYE, spot.z);
            shot(context, singleplayer, eye, eye.add(blocks, 12, centre.z - spot.z), "town-at-" + blocks);
        }
        int before = context.computeOnClient(
                client -> client.options.renderDistance().get());
        for (int chunks : new int[] {2, 6, 12}) {
            context.runOnClient(client -> client.options.renderDistance().set(chunks));
            shot(context, singleplayer, spot.add(0, EYE, 0), spot.add(100, EYE + 1.5, 0), "render-distance-" + chunks);
        }
        context.runOnClient(client -> client.options.renderDistance().set(before));
    }

    /** A signed-on player walks down the road from its head, the lamps coming on ahead. */
    private void walk(ClientGameTestContext context, TestSingleplayerContext singleplayer, HaulRoad road) {
        BlockPos head = road.spawnSpots().getFirst().pos();
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SURVIVAL);
            player.teleportTo(
                    server.overworld(), head.getX() + 0.5, head.getY(), head.getZ() + 0.5, Set.of(), EAST, 2f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(SETTLE_TICKS);
        singleplayer
                .getServer()
                .runOnServer(server -> Charters.found(server, player(server).getUUID(), "Haul Road"));
        context.getInput().holdKey(options -> options.keyUp);
        for (int i = 0; i < WALK_FRAMES; i++) {
            // The test pack's sample chapter pops its placeholder step, and the welcome transmission holds the screen.
            context.runOnClient(client -> StepToast.dismissShown());
            if (i % 20 == 10) {
                context.getInput().pressKey(options -> TransmissionDismissKeys.DISMISS);
            }
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        context.getInput().releaseKey(options -> options.keyUp);
        screenshot(context, "walk-end");
    }

    private void shot(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 eye, Vec3 target, String name) {
        teleportLooking(singleplayer, eye.subtract(0, EYE, 0), eye, target);
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(SETTLE_TICKS);
        screenshot(context, name);
    }

    private static void lightAll(ServerLevel level, HaulRoad road) {
        for (BlockPos lamp : road.lamps()) {
            level.getChunk(lamp);
            BlockState state = level.getBlockState(lamp);
            if (state.is(ColonyBlocks.COMPANY_LAMP)) {
                level.setBlock(lamp, state.setValue(TextureProperties.ACTIVE, true), Block.UPDATE_ALL);
            }
        }
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
