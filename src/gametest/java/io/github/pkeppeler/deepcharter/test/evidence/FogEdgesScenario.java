package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.CavernSky;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScreenBox;
import io.github.pkeppeler.deepcharter.test.support.ShaftViews;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evidence scenario "fog-edges" (#1201, #1213): stills of where a fog used to brighten and of every water tint. It
 * shows each layer's hall with and without night vision; the camera falling under night vision from the last layer
 * into the unbuilt depth and from the surface into layer 1, the latter also from a pod's seat; water at the top of
 * layer 1; the Drowned Road's water from over and under it, on foot and from a pod; a lit pool and spill at every
 * depth and one in layer 1's own rock; and the view under water at the surface and in every layer. Each still's middle is logged as
 * depth and one in layer 1's own rock; and the view under water at the surface and in every layer. Each still's middle
 * is logged as {@code [fog-edges] <name>: <colour>}, so two runs compare by number.
public class FogEdgesScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger(FogEdgesScenario.class);
    private static final int X = 7_000;
    private static final int Z = 7_000;
    /** Between the sites, so none shares a chunk with another. */
    private static final int STEP = 320;

    private static final float EAST = -90f;
    private static final long DUSK = 0;
    /** Feet rows against a band's edge: positive over it, negative under it. */
    private static final int[] EDGE_ROWS = {8, 2, -2, -6, -10, -12, -14, -16, -24};

    @Override
    protected String name() {
        return "fog-edges";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            TestServerContext server = singleplayer.getServer();
            server.runCommand("gamerule advance_time false");
            ClientChecks.withRenderDistance(context, ShaftViews.RENDER_DISTANCE, () -> {
                layerHalls(context, server);
                unbuiltEdge(context, server);
                surfaceEdge(context, server);
                surfaceWater(context, server);
                drownedRoad(context, server);
                pools(context, server);
                descentFromPod(context, server);
                naturalRockPool(context, server);
                underWaterAtTheSurface(context, server);
                underWaterInTheLayers(context, server);
            });
            frame(context);
        }
    }

    /** A lit hall in the middle zone of each layer, without and with night vision. */
    private void layerHalls(ClientGameTestContext context, TestServerContext server) {
        for (int layer = 1; layer <= CampaignBands.LAYERS.size(); layer++) {
            int number = layer;
            BlockPos feet = server.computeOnServer(s -> hallFeet(s, number, X));
            server.runOnServer(s -> {
                ServerLevel level = TestLayers.level(s, number);
                carve(level, feet.offset(-4, -1, -20), feet.offset(48, 8, 20), Blocks.AIR);
                carve(level, feet.offset(-4, -2, -20), feet.offset(48, -2, 20), Blocks.COBBLED_DEEPSLATE);
                for (int east : new int[] {6, 14, 26}) {
                    level.setBlock(feet.offset(east, -1, 4), Blocks.GLOWSTONE.defaultBlockState(), 3);
                    level.setBlock(feet.offset(east, -1, -4), Blocks.COBBLED_DEEPSLATE.defaultBlockState(), 3);
                }
            });
            look(context, server, number, feet, 5f, false, "hall-layer-" + layer);
            look(context, server, number, feet, 5f, true, "hall-layer-" + layer + "-night-vision");
        }
    }

    /** A standing place in the middle of the second zone of {@code layer}; the Drowned Road's in the last layer. */
    private static BlockPos hallFeet(MinecraftServer server, int layer, int x) {
        LayerChain.Band band = TestLayers.band(TestLayers.level(server, layer), layer);
        Zones.Span zone = Zones.span(band, 1);
        return new BlockPos(x, (zone.low() + zone.high()) / 2, Z);
    }

    private static void carve(ServerLevel level, BlockPos from, BlockPos to, Block fill) {
        RoomCarver.carve(level, from, to, fill.defaultBlockState());
    }

    /** The camera's way down from the last layer into the unbuilt depth, under night vision. */
    private void unbuiltEdge(ClientGameTestContext context, TestServerContext server) {
        int last = CampaignBands.lastLayer();
        BlockPos edge = server.computeOnServer(s -> {
            ServerLevel level = TestLayers.level(s, last);
            BlockPos at = new BlockPos(X + STEP, TestLayers.band(level, last).minY(), Z);
            carve(level, at.offset(-40, -40, -40), at.offset(40, 14, 40), Blocks.AIR);
            return at;
        });
        for (int row : EDGE_ROWS) {
            look(context, server, last, edge.above(row), 0f, true, "unbuilt-edge-night-vision-" + row(row));
        }
    }

    /** The camera's way down from the surface into layer 1, under night vision. */
    private void surfaceEdge(ClientGameTestContext context, TestServerContext server) {
        BlockPos edge = new BlockPos(X + 2 * STEP, CampaignBands.SURFACE.minY(), Z);
        server.runOnServer(
                s -> carve(TestLayers.level(s, 1), edge.offset(-40, -40, -40), edge.offset(40, 14, 40), Blocks.AIR));
        for (int row : EDGE_ROWS) {
            look(context, server, 1, edge.above(row), 0f, true, "surface-edge-night-vision-" + row(row));
        }
    }

    /** Water placed at the top of layer 1, seen from under it once the eyes have adjusted. */
    private void surfaceWater(ClientGameTestContext context, TestServerContext server) {
        BlockPos edge = new BlockPos(X + 3 * STEP, CampaignBands.SURFACE.minY(), Z);
        server.runOnServer(
                s -> carve(TestLayers.level(s, 1), edge.offset(-4, -28, -20), edge.offset(48, 6, 20), Blocks.WATER));
        for (int row : new int[] {-2, -8, -24}) {
            look(context, server, 1, edge.above(row), 0f, false, "surface-water-" + row(row));
            eyesAdjusted(context);
            shot(context, "surface-water-adjusted-" + row(row));
        }
    }

    /** The Drowned Road's water, with lamps: from over it and under it, on foot and from a pod's seat. */
    private void drownedRoad(ClientGameTestContext context, TestServerContext server) {
        int last = CampaignBands.lastLayer();
        BlockPos surface = server.computeOnServer(s -> hallFeet(s, last, X + 4 * STEP));
        server.runOnServer(s -> {
            ServerLevel level = TestLayers.level(s, last);
            carve(level, surface.offset(-6, -14, -14), surface.offset(40, 8, 14), Blocks.AIR);
            carve(level, surface.offset(-6, -15, -14), surface.offset(40, -15, 14), Blocks.COBBLED_DEEPSLATE);
            carve(level, surface.offset(-6, -14, -14), surface.offset(40, -1, 14), Blocks.WATER);
            carve(level, surface.offset(-6, -1, -14), surface.offset(-3, -1, 14), Blocks.COBBLED_DEEPSLATE);
            for (int east : new int[] {8, 18}) {
                level.setBlock(surface.offset(east, -9, 3), Blocks.GLOWSTONE.defaultBlockState(), 3);
                level.setBlock(surface.offset(east, 2, -4), Blocks.GLOWSTONE.defaultBlockState(), 3);
                level.setBlock(surface.offset(east, -1, -7), Blocks.COBBLED_DEEPSLATE.defaultBlockState(), 3);
            }
        });
        ClientWait.lightSettled(context, server, last, surface.getX(), surface.getZ(), 3);
        BlockPos over = surface.offset(-4, 0, 0);
        BlockPos under = surface.offset(0, -8, 0);
        stand(context, server, last, over, 20f);
        ShaftViews.nightVision(server, false);
        onFoot(context, server);
        shot(context, "drowned-road-over-on-foot");
        ShaftViews.nightVision(server, true);
        context.waitTicks(10);
        shot(context, "drowned-road-over-on-foot-night-vision");
        ShaftViews.nightVision(server, false);
        stand(context, server, last, under, 0f);
        onFoot(context, server);
        eyesAdjusted(context);
        shot(context, "drowned-road-under-on-foot");
        inPod(context, server, last, surface.offset(0, -3, 0), 25f);
        shot(context, "drowned-road-surface-in-pod");
        inPod(context, server, last, under, 0f);
        eyesAdjusted(context);
        shot(context, "drowned-road-under-in-pod");
    }

    /**
     * A lit pool with a spill into it, at the surface's depth and in the middle of each layer's second zone, seen from
     * above: the water's own tint, its flow and its surface.
     */
    private void pools(ClientGameTestContext context, TestServerContext server) {
        for (int layer = 0; layer <= CampaignBands.LAYERS.size(); layer++) {
            int number = layer;
            BlockPos floor = server.computeOnServer(s -> number == 0
                    ? new BlockPos(X + 5 * STEP, CampaignBands.SURFACE.minY() + 24, Z)
                    : hallFeet(s, number, X + 5 * STEP));
            server.runOnServer(s -> {
                ServerLevel level = TestLayers.level(s, 1);
                carve(level, floor.offset(-6, -1, -8), floor.offset(14, 8, 8), Blocks.AIR);
                carve(level, floor.offset(-6, -2, -8), floor.offset(14, -1, 8), Blocks.COBBLED_DEEPSLATE);
                carve(level, floor.offset(0, -1, -3), floor.offset(6, -1, 3), Blocks.WATER);
                carve(level, floor.offset(8, 0, -1), floor.offset(10, 2, 1), Blocks.COBBLED_DEEPSLATE);
                level.setBlock(floor.offset(9, 3, 0), Blocks.WATER.defaultBlockState(), 3);
                for (int side : new int[] {-5, 5}) {
                    level.setBlock(floor.offset(3, 1, side), Blocks.GLOWSTONE.defaultBlockState(), 3);
                    level.setBlock(floor.offset(9, 1, side), Blocks.GLOWSTONE.defaultBlockState(), 3);
                }
            });
            ShaftViews.nightVision(server, false);
            stand(context, server, 1, floor.offset(-4, 3, 0), 32f);
            context.waitTicks(120);
            shot(context, "pool-" + (layer == 0 ? "surface" : "layer-" + layer));
        }
    }

    /** The way down from the surface into layer 1 under night vision, as a pilot sees it from the pod's seat. */
    private void descentFromPod(ClientGameTestContext context, TestServerContext server) {
        BlockPos edge = new BlockPos(X + 6 * STEP, CampaignBands.SURFACE.minY(), Z);
        server.runOnServer(
                s -> carve(TestLayers.level(s, 1), edge.offset(-40, -40, -40), edge.offset(40, 14, 40), Blocks.AIR));
        ClientWait.lightSettled(context, server, 1, edge.getX(), edge.getZ(), 3);
        for (int row : EDGE_ROWS) {
            ShaftViews.nightVision(server, true);
            inPod(context, server, 1, edge.above(row), 0f);
            shot(context, "surface-edge-in-pod-night-vision-" + row(row));
            server.runOnServer(s -> {
                ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
                if (player.getVehicle() instanceof PodEntity pod) {
                    player.stopRiding();
                    pod.discard();
                }
            });
        }
        ShaftViews.nightVision(server, false);
    }

    /** A lit pool and spill in a room cut into layer 1's own rock, its floor and walls left as they generate. */
    private void naturalRockPool(ClientGameTestContext context, TestServerContext server) {
        BlockPos floor = server.computeOnServer(s -> hallFeet(s, 1, X + 7 * STEP));
        server.runOnServer(s -> {
            ServerLevel level = TestLayers.level(s, 1);
            carve(level, floor.offset(-6, 0, -6), floor.offset(12, 6, 6), Blocks.AIR);
            carve(level, floor.offset(0, -1, -3), floor.offset(6, -1, 3), Blocks.WATER);
            carve(level, floor.offset(8, 0, -1), floor.offset(10, 2, 1), Blocks.COBBLED_DEEPSLATE);
            level.setBlock(floor.offset(9, 3, 0), Blocks.WATER.defaultBlockState(), 3);
            for (int side : new int[] {-5, 5}) {
                level.setBlock(floor.offset(3, 1, side), Blocks.GLOWSTONE.defaultBlockState(), 3);
                level.setBlock(floor.offset(9, 1, side), Blocks.GLOWSTONE.defaultBlockState(), 3);
            }
        });
        stand(context, server, 1, floor.offset(-4, 3, 0), 32f);
        context.waitTicks(120);
        shot(context, "pool-layer-1-natural-rock");
    }

    /** Under the water of a pool dug into the surface's own ground, looking along it. */
    private void underWaterAtTheSurface(ClientGameTestContext context, TestServerContext server) {
        BlockPos ground = server.computeOnServer(s -> ShaftViews.ground(TestLayers.level(s, 1), X + 8 * STEP, Z));
        server.runOnServer(s ->
                carve(TestLayers.level(s, 1), ground.offset(-4, -10, -12), ground.offset(32, -1, 12), Blocks.WATER));
        stand(context, server, 1, ground.offset(0, -6, 0), -10f);
        eyesAdjusted(context);
        shot(context, "surface-pool-under");
    }

    /** Under the water of a flooded hall in each layer, lit by glowstone, looking along it. */
    private void underWaterInTheLayers(ClientGameTestContext context, TestServerContext server) {
        for (int layer = 1; layer <= CampaignBands.LAYERS.size(); layer++) {
            int number = layer;
            BlockPos feet = server.computeOnServer(s -> hallFeet(s, number, X + 9 * STEP));
            server.runOnServer(s -> {
                ServerLevel level = TestLayers.level(s, number);
                carve(level, feet.offset(-4, -4, -12), feet.offset(32, 6, 12), Blocks.WATER);
                carve(level, feet.offset(-4, -5, -12), feet.offset(32, -5, 12), Blocks.COBBLED_DEEPSLATE);
                for (int east : new int[] {4, 12, 24}) {
                    level.setBlock(feet.offset(east, -4, 5), Blocks.GLOWSTONE.defaultBlockState(), 3);
                    level.setBlock(feet.offset(east, -4, -5), Blocks.GLOWSTONE.defaultBlockState(), 3);
                }
            });
            stand(context, server, number, feet, -10f);
            eyesAdjusted(context);
            shot(context, "layer-" + number + "-pool-under");
        }
    }

    private static void onFoot(ClientGameTestContext context, TestServerContext server) {
        server.runOnServer(s -> {
            ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.CREATIVE);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        });
        context.waitTicks(10);
    }

    private static void inPod(
            ClientGameTestContext context, TestServerContext server, int layer, BlockPos feet, float pitch) {
        server.runOnServer(s -> s.getPlayerList().getPlayers().getFirst().stopRiding());
        stand(context, server, layer, feet, pitch);
        onFoot(context, server);
        ClientWait.arrived(context, server);
        server.runOnServer(s -> {
            ServerLevel level = TestLayers.level(s, layer);
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
            pod.setYRot(EAST);
            pod.setNoGravity(true);
            level.addFreshEntity(pod);
            if (!s.getPlayerList().getPlayers().getFirst().startRiding(pod)) {
                throw new AssertionError("the pilot could not mount the pod");
            }
        });
        ClientWait.until(context, "the pilot seated", client -> client.player != null && client.player.isPassenger());
        context.runOnClient(client -> {
            if (client.player != null) {
                client.player.setYRot(EAST);
                client.player.setXRot(pitch);
            }
        });
        context.waitTicks(20);
    }

    private static void stand(
            ClientGameTestContext context, TestServerContext server, int layer, BlockPos feet, float pitch) {
        CavernSky.stand(
                context,
                server,
                s -> TestLayers.level(s, layer),
                feet,
                new CavernSky.View("fog-edges", DUSK, EAST, pitch));
    }

    private void look(
            ClientGameTestContext context,
            TestServerContext server,
            int layer,
            BlockPos feet,
            float pitch,
            boolean nightVision,
            String name) {
        ShaftViews.nightVision(server, nightVision);
        stand(context, server, layer, feet, pitch);
        context.waitTicks(10);
        shot(context, name);
    }

    private static void eyesAdjusted(ClientGameTestContext context) {
        context.waitTicks(640);
    }

    private void shot(ClientGameTestContext context, String name) {
        screenshot(context, name);
        LOGGER.info(
                "[fog-edges] {}: {}",
                name,
                ScreenBox.boxMedian(screenshotsDir().resolve(name + ".png")).medianHex());
    }

    private static String row(int row) {
        return row >= 0 ? "over-" + row : "under-" + -row;
    }
}
