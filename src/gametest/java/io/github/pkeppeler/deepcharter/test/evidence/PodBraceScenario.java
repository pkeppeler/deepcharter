package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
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
 * Evidence scenario "pod-brace" (#378): a pilot with 8 hull and four ore in the bay drills down a shaft of layer 1 towards the breach crust. The crust takes 8
 * hull a row and has 3 rows, 24 in all, so the HUD warns from 16 slabs up: the slabs down, the hull, and what the crust takes. The pod stops on the crust and a
 * breach brace is fitted (as if bought at the upgrade terminal). It burns two ore into hull, 8 to 32, the warning goes, and the pod bores the crust into layer 2
 * with 8 hull left.
 *
 * <p>The pod is a Prospector with the tier 3 console (#689). Every still sits inside layer 1's signal-decay band (onset 36, blackout 6), where the stock
 * console's readout plate fails (threshold 0.45; decay 0.83 at the first warning, 1 at the crust) and blanks the warning. Tier 3 has a share of 0, so the plate
 * never decays. Tier 2 (share 0.3) would clear the first warning (0.09) but not the crust (0.87).
 */
public class PodBraceScenario extends EvidenceScenario {
    private static final int X = 4900;
    private static final int Z = 5000;
    private static final int CRUST_TOP_Y = TestLayers.worldY(1, LayerTuning.DEFAULT.crustThickness());
    private static final int FLOOR_Y = CRUST_TOP_Y + 12;
    private static final int RADIUS = 6;
    private static final int TICKS_PER_FRAME = 4;
    private static final int MAX_TICKS = 6000;
    private static final float LOOK_DOWN = 30f;
    private static final float FACING_EAST = -90f;
    private static final float HULL = 8f;
    private static final float CRUST = 24f;
    private static final int ORE = 4;
    // One row: a 2-block drop lands under the hard-landing speed; the default 8 rows wreck the braced pod (#1374).
    private static final int POCKET_ROWS = 1;

    @Override
    protected String name() {
        return "pod-brace";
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
                player.teleportTo(one, X, FLOOR_Y, Z, Set.of(), FACING_EAST, LOOK_DOWN, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, RADIUS);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, one);
                pod.setPos(X, FLOOR_Y, Z);
                pod.setYRot(FACING_EAST);
                one.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ComponentTrack.FUEL_TANK, 2);
                ScannerPods.fit(server, player, pod, ComponentTrack.CONSOLE, ComponentTrack.CONSOLE.maxTier());
                pod.setFuel(100f);
                pod.setHull(HULL);
                for (int i = 0; i < ORE; i++) {
                    pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
                }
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
            for (int i = 0; i < 4; i++) {
                frame(context);
                context.waitTicks(TICKS_PER_FRAME);
            }
            screenshot(context, "pod-brace-open-room");

            // Hold the drill down to the top of the crust, with the warning on the way.
            context.getInput().holdKey(options -> options.keySprint);
            boolean warned = false;
            int ticks = 0;
            while (feetY(singleplayer) > CRUST_TOP_Y + 0.01 && ticks < MAX_TICKS) {
                context.waitTicks(TICKS_PER_FRAME);
                ticks += TICKS_PER_FRAME;
                frame(context);
                if (!warned && feetY(singleplayer) < CRUST_TOP_Y + 8) {
                    warned = true;
                    screenshot(context, "pod-brace-warning");
                }
            }
            context.getInput().releaseKey(options -> options.keySprint);
            if (!warned || feetY(singleplayer) > CRUST_TOP_Y + 0.01) {
                throw new AssertionError(
                        "The pod should drill down to the crust with the warning shown on the way, warned " + warned
                                + ", it is at " + feetY(singleplayer));
            }
            context.waitTicks(20);
            screenshot(context, "pod-brace-on-the-crust");

            // The brace is fitted (as if bought at the upgrade terminal). It waits for the pod to rest, then burns two
            // ore: 8 hull to 20, to 32.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                ScannerPods.fit(server, player, TestEntities.vehicle(player, PodEntity.class), ComponentTrack.BRACE, 1);
            });
            context.waitTicks(2);
            screenshot(context, "pod-brace-bracing");
            ClientWait.until(
                    context,
                    "the hull patched over the crust's price",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && pod.hull() > CRUST + 1);
            for (int i = 0; i < 4; i++) {
                frame(context);
                context.waitTicks(TICKS_PER_FRAME);
            }
            screenshot(context, "pod-brace-patched");

            // Through the crust: three rows, 8 hull each.
            context.getInput().holdKey(options -> options.keySprint);
            ticks = 0;
            while (!context.computeOnClient(client -> TestLayers.clientIsIn(client, 2)) && ticks < MAX_TICKS) {
                context.waitTicks(TICKS_PER_FRAME);
                ticks += TICKS_PER_FRAME;
                frame(context);
            }
            context.getInput().releaseKey(options -> options.keySprint);
            ClientWait.until(context, "the pod in layer 2", client -> TestLayers.clientIsIn(client, 2));
            context.waitTicks(120);
            for (int i = 0; i < 6; i++) {
                frame(context);
                context.waitTicks(TICKS_PER_FRAME);
            }
            float hull = singleplayer
                    .getServer()
                    .computeOnServer(server -> TestEntities.vehicle(
                                    server.getPlayerList().getPlayers().getFirst(), PodEntity.class)
                            .hull());
            screenshot(context, "pod-brace-crossed");
            if (hull < 1f) {
                throw new AssertionError("A pod patched over the crust's price crosses it alive, it has " + hull);
            }
        }
    }

    private static double feetY(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> TestEntities.vehicle(
                                server.getPlayerList().getPlayers().getFirst())
                        .getY());
    }

    /** A stone bed over three rows of breach crust over a pocket, under an open room. */
    private static void build(ServerLevel level) {
        RoomCarver.carve(
                level,
                X - RADIUS,
                X + RADIUS,
                TestLayers.worldY(1, 0),
                TestLayers.worldY(1, 2),
                Z - RADIUS,
                Z + RADIUS,
                LayerBlocks.BREACH_CRUST);
        RoomCarver.carvePocketBelow(level, 1, X - RADIUS, X + RADIUS, Z - RADIUS, Z + RADIUS, POCKET_ROWS);
        RoomCarver.carve(level, X - RADIUS, X + RADIUS, CRUST_TOP_Y, FLOOR_Y - 1, Z - RADIUS, Z + RADIUS, Blocks.STONE);
        RoomCarver.carve(
                level,
                new BlockPos(X - RADIUS, FLOOR_Y, Z - RADIUS),
                new BlockPos(X + RADIUS, FLOOR_Y + 9, Z + RADIUS),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
        for (BlockPos lamp : new BlockPos[] {
            new BlockPos(X + RADIUS, FLOOR_Y + 3, Z),
            new BlockPos(X - RADIUS, FLOOR_Y + 3, Z),
            new BlockPos(X, FLOOR_Y + 3, Z + RADIUS),
            new BlockPos(X, FLOOR_Y + 3, Z - RADIUS),
            new BlockPos(X - 2, FLOOR_Y - 2, Z),
            new BlockPos(X + 1, FLOOR_Y - 4, Z - 1),
            new BlockPos(X - 2, FLOOR_Y - 6, Z - 1),
            new BlockPos(X + 1, FLOOR_Y - 8, Z),
            new BlockPos(X - 2, FLOOR_Y - 10, Z),
            new BlockPos(X + 1, FLOOR_Y - 11, Z - 1),
            new BlockPos(X - 2, FLOOR_Y - 12, Z)
        }) {
            level.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), 3);
        }
    }
}
