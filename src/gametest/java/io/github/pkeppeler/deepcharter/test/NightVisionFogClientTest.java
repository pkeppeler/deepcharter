package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.test.support.CavernSky;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScreenBox;
import io.github.pkeppeler.deepcharter.test.support.ShaftViews;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #1201 and #1213, in air and water of the campaign level past the fog's end. Under the surface
 * night vision changes the fog by no more than the render rounds, mid layer and where the camera blends the last
 * layer into the unbuilt depth; over the surface it still brightens it. Water placed at the top of layer 1, where the
 * camera blends the surface in, stays dark once the eyes have adjusted.
 */
public class NightVisionFogClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(NightVisionFogClientTest.class);
    private static final int X = 9_000;
    private static final int Z = 9_000;
    /** Between the sites, so none shares a chunk with another. */
    private static final int STEP = 320;
    /** A channel of two frames of the same fog may differ by this much. */
    private static final int ROUNDING = 2;
    /** The brightest a channel of dark water may be, as {@code UnderwaterFog}'s. */
    private static final int DARK = 40;
    /** The surface's night fog is brightened by at least this much on its brightest channel. */
    private static final int LIFTED = 60;

    private static final float EAST = -90f;
    /** The camera's feet over (positive) and under the surface's lower edge, top to bottom, every other block. */
    private static final int[] EDGE_ROWS =
            IntStream.rangeClosed(0, 11).map(i -> 8 - 2 * i).toArray();
    /**
     * The most the fog's brightest channel may fall from one row to the next. The fade measures 40 at its
     * steepest; a lift that switched off at a line would fall by 100 or more.
     */
    private static final int STEEPEST_STEP = 60;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            TestServerContext server = singleplayer.getServer();
            server.runCommand("gamerule advance_time false");
            List<String> wrong = new ArrayList<>();
            ClientChecks.withRenderDistance(context, ShaftViews.RENDER_DISTANCE, () -> {
                try {
                    underTheSurface(context, server, wrong);
                    overTheSurface(context, server, wrong);
                    downIntoLayerOne(context, server, wrong);
                    waterAtTheTop(context, server, wrong);
                } finally {
                    ShaftViews.nightVision(server, false);
                }
            });
            ClientChecks.require(wrong.isEmpty(), String.join("; ", wrong));
        }
    }

    private static void underTheSurface(ClientGameTestContext context, TestServerContext server, List<String> wrong) {
        List<BlockPos> feet =
                new ArrayList<>(server.computeOnServer(s -> IntStream.rangeClosed(1, CampaignBands.LAYERS.size())
                        .mapToObj(layer -> {
                            Zones.Span zone = Zones.span(TestLayers.band(TestLayers.level(s, layer), layer), 1);
                            return new BlockPos(X + STEP * layer, (zone.low() + zone.high()) / 2, Z);
                        })
                        .toList()));
        // Eight blocks under the last layer's floor, where the camera still blends that layer in.
        int last = CampaignBands.lastLayer();
        feet.add(server.computeOnServer(s ->
                new BlockPos(X, TestLayers.band(TestLayers.level(s, last), last).minY() - 8, Z)));
        for (BlockPos at : feet) {
            room(server, at);
            int[] plain = shot(context, server, at, false, "night-vision-fog-" + at.getY() + "-off");
            int[] lit = shot(context, server, at, true, "night-vision-fog-" + at.getY() + "-on");
            if (IntStream.range(0, 3).anyMatch(c -> Math.abs(plain[c] - lit[c]) > ROUNDING)) {
                wrong.add("at y %d night vision turns the fog %s into %s".formatted(at.getY(), hex(plain), hex(lit)));
            }
        }
    }

    private static void overTheSurface(ClientGameTestContext context, TestServerContext server, List<String> wrong) {
        BlockPos at = new BlockPos(X - STEP, CampaignBands.SURFACE.minY() + 24, Z);
        room(server, at);
        int[] plain = shot(context, server, at, false, "night-vision-fog-surface-off");
        int[] lit = shot(context, server, at, true, "night-vision-fog-surface-on");
        if (IntStream.range(0, 3).map(c -> lit[c] - plain[c]).max().orElse(0) < LIFTED) {
            wrong.add("over the surface night vision should still brighten the fog, read %s without and %s with"
                    .formatted(hex(plain), hex(lit)));
        }
    }

    /** Night vision's lift fades with the camera's blend of the surface into layer 1, so no depth shows a jump. */
    private static void downIntoLayerOne(ClientGameTestContext context, TestServerContext server, List<String> wrong) {
        BlockPos edge = new BlockPos(X - 3 * STEP, CampaignBands.SURFACE.minY(), Z);
        server.runOnServer(s -> RoomCarver.carve(
                TestLayers.level(s, 1),
                edge.offset(-40, -28, -40),
                edge.offset(40, 14, 40),
                Blocks.AIR.defaultBlockState()));
        List<Integer> brightest = new ArrayList<>();
        for (int row : EDGE_ROWS) {
            int[] colour = shot(context, server, edge.above(row), true, "night-vision-fog-edge-" + row);
            brightest.add(Math.max(colour[0], Math.max(colour[1], colour[2])));
        }
        for (int i = 1; i < brightest.size(); i++) {
            int fall = brightest.get(i - 1) - brightest.get(i);
            if (fall > STEEPEST_STEP || fall < -ROUNDING) {
                wrong.add(
                        "on the way into layer 1 the night vision fog's brightest channel goes %s, a jump at %d blocks"
                                .formatted(brightest, EDGE_ROWS[i]));
                return;
            }
        }
        if (brightest.getFirst() - brightest.getLast() < 2 * STEEPEST_STEP) {
            wrong.add("the reads do not cross the fade: the brightest channel goes " + brightest);
        }
    }

    private static void waterAtTheTop(ClientGameTestContext context, TestServerContext server, List<String> wrong) {
        BlockPos edge = new BlockPos(X - 2 * STEP, CampaignBands.SURFACE.minY(), Z);
        server.runOnServer(s -> RoomCarver.carve(
                TestLayers.level(s, 1),
                edge.offset(-4, -28, -20),
                edge.offset(48, 6, 20),
                Blocks.WATER.defaultBlockState()));
        ShaftViews.nightVision(server, false);
        for (int below : new int[] {2, 8}) {
            BlockPos at = edge.below(below);
            stand(context, server, at);
            ClientWait.until(
                    context,
                    "the camera under the water " + below + " blocks under the surface, its eyes adjusted",
                    client -> client.player != null
                            && client.player.isUnderWater()
                            && client.player.getWaterVision() >= 1f);
            ScreenBox box = ScreenBox.boxMedian(ClientChecks.skyShot(context, "night-vision-fog-water-" + below));
            LOGGER.info("[night-vision-fog] water {} under the surface: {}", below, box.medianHex());
            if (IntStream.range(0, 3).anyMatch(c -> box.median(c) > DARK)) {
                wrong.add("water %d blocks under the surface reads %s".formatted(below, box.medianHex()));
            }
        }
    }

    /** A closed box of air round {@code feet}, its walls past the end of every fog. */
    private static void room(TestServerContext server, BlockPos feet) {
        server.runOnServer(s -> RoomCarver.carve(
                TestLayers.level(s, 1),
                feet.offset(-4, -1, -20),
                feet.offset(56, 12, 20),
                Blocks.AIR.defaultBlockState()));
    }

    private static int[] shot(
            ClientGameTestContext context, TestServerContext server, BlockPos feet, boolean nightVision, String name) {
        ShaftViews.nightVision(server, nightVision);
        stand(context, server, feet);
        context.waitTicks(10);
        ScreenBox box = ScreenBox.boxMedian(ClientChecks.skyShot(context, name));
        LOGGER.info("[night-vision-fog] {}: {}", name, box.medianHex());
        return new int[] {box.median(0), box.median(1), box.median(2)};
    }

    private static void stand(ClientGameTestContext context, TestServerContext server, BlockPos feet) {
        CavernSky.stand(
                context,
                server,
                s -> TestLayers.level(s, 1),
                feet,
                new CavernSky.View("night-vision-fog", 0, EAST, 0f));
    }

    private static String hex(int[] colour) {
        return "#%02x%02x%02x".formatted(colour[0], colour[1], colour[2]);
    }
}
