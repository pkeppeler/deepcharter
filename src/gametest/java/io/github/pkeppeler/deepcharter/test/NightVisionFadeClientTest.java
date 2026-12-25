package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.NightVisionShots;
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
 * Client GameTest for #1201 and #1213 at the surface's lower edge, where the camera blends the surface into layer 1.
 * Night vision's lift fades with that blend, so no depth shows a jump, and water placed there stays dark once the eyes
 * have adjusted.
 */
public class NightVisionFadeClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(NightVisionFadeClientTest.class);
    private static final int X = 9_000;
    private static final int Z = 9_640;
    /** Between the two sites, so they share no chunk. */
    private static final int STEP = 320;
    /** A channel of two frames of the same fog may differ by this much. */
    private static final int ROUNDING = 2;
    /** The brightest a channel of dark water may be, as {@code UnderwaterFog}'s. */
    private static final int DARK = 40;
    /** The camera's feet over (positive) and under the edge, top to bottom, where the fade is steep. */
    private static final int[] EDGE_ROWS = {4, 2, 0, -2, -4, -6, -8};
    /**
     * The most the fog's brightest channel may fall from one row to the next. The fade measures 40 at its steepest; a
     * lift that switched off at a line would fall by 100 or more.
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
                    downIntoLayerOne(context, server, wrong);
                    waterAtTheTop(context, server, wrong);
                } finally {
                    ShaftViews.nightVision(server, false);
                }
            });
            ClientChecks.require(wrong.isEmpty(), String.join("; ", wrong));
        }
    }

    private static void downIntoLayerOne(ClientGameTestContext context, TestServerContext server, List<String> wrong) {
        BlockPos edge = new BlockPos(X, CampaignBands.SURFACE.minY(), Z);
        server.runOnServer(s -> RoomCarver.carve(
                TestLayers.level(s, 1),
                edge.offset(-4, -10, -20),
                edge.offset(48, 14, 20),
                Blocks.AIR.defaultBlockState()));
        List<Integer> brightest = new ArrayList<>();
        for (int row : EDGE_ROWS) {
            int[] colour = NightVisionShots.shot(context, server, edge.above(row), true, "night-vision-fade-" + row);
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
        BlockPos edge = new BlockPos(X - STEP, CampaignBands.SURFACE.minY(), Z);
        server.runOnServer(s -> RoomCarver.carve(
                TestLayers.level(s, 1),
                edge.offset(-4, -22, -20),
                edge.offset(48, 4, 20),
                Blocks.WATER.defaultBlockState()));
        ShaftViews.nightVision(server, false);
        for (int below : new int[] {2, 8}) {
            NightVisionShots.stand(context, server, edge.below(below));
            ClientWait.until(
                    context,
                    "the camera under the water " + below + " blocks under the surface, its eyes adjusted",
                    client -> client.player != null
                            && client.player.isUnderWater()
                            && client.player.getWaterVision() >= 1f);
            ScreenBox box = ScreenBox.boxMedian(ClientChecks.skyShot(context, "night-vision-fade-water-" + below));
            LOGGER.info("[night-vision-fade] water {} under the surface: {}", below, box.medianHex());
            if (IntStream.range(0, 3).anyMatch(c -> box.median(c) > DARK)) {
                wrong.add("water %d blocks under the surface reads %s".formatted(below, box.medianHex()));
            }
        }
    }
}
