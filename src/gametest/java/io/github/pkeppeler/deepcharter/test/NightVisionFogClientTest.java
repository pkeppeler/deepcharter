package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.NightVisionShots;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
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

/**
 * Client GameTest for #1201, in the campaign level past the fog's end. Under the surface night vision changes the fog by
 * no more than the render rounds, in the middle of the first and the last layer and where the camera blends the last
 * layer into the unbuilt depth; over the surface it still brightens it. {@code NightVisionFadeClientTest} reads the way
 * between them.
 */
public class NightVisionFogClientTest implements FabricClientGameTest {
    private static final int X = 9_000;
    private static final int Z = 9_000;
    /** Between the sites, so none shares a chunk with another. */
    private static final int STEP = 320;
    /** A channel of two frames of the same fog may differ by this much. */
    private static final int ROUNDING = 2;
    /** The surface's night fog is brightened by at least this much on its brightest channel. */
    private static final int LIFTED = 60;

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
                } finally {
                    ShaftViews.nightVision(server, false);
                }
            });
            ClientChecks.require(wrong.isEmpty(), String.join("; ", wrong));
        }
    }

    private static void underTheSurface(ClientGameTestContext context, TestServerContext server, List<String> wrong) {
        List<BlockPos> feet = new ArrayList<>(server.computeOnServer(s -> IntStream.of(1, CampaignBands.lastLayer())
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
            int[] plain = NightVisionShots.shot(context, server, at, false, "night-vision-fog-" + at.getY() + "-off");
            int[] lit = NightVisionShots.shot(context, server, at, true, "night-vision-fog-" + at.getY() + "-on");
            if (IntStream.range(0, 3).anyMatch(c -> Math.abs(plain[c] - lit[c]) > ROUNDING)) {
                wrong.add("at y %d night vision turns the fog %s into %s".formatted(at.getY(), hex(plain), hex(lit)));
            }
        }
    }

    private static void overTheSurface(ClientGameTestContext context, TestServerContext server, List<String> wrong) {
        BlockPos at = new BlockPos(X - STEP, CampaignBands.SURFACE.minY() + 24, Z);
        room(server, at);
        int[] plain = NightVisionShots.shot(context, server, at, false, "night-vision-fog-surface-off");
        int[] lit = NightVisionShots.shot(context, server, at, true, "night-vision-fog-surface-on");
        if (IntStream.range(0, 3).map(c -> lit[c] - plain[c]).max().orElse(0) < LIFTED) {
            wrong.add("over the surface night vision should still brighten the fog, read %s without and %s with"
                    .formatted(hex(plain), hex(lit)));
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

    private static String hex(int[] colour) {
        return "#%02x%02x%02x".formatted(colour[0], colour[1], colour[2]);
    }
}
