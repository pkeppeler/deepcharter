package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.scanner.ExploredPictureProbe;
import io.github.pkeppeler.deepcharter.test.support.GridBlocks;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for the explored map with a full campaign's worth of ground (#2264): what a drawing works out follows
 * what has changed, not the size of the map. The milliseconds are logged, for the PR; the test holds the work alone.
 * Also what shows in the scan's frame beside its plane.
 */
public class ExploredPictureClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("ExploredPictureClientTest");

    /** Cubes from the cut to one that no outline reaches. */
    private static final int OUT_OF_REACH = 4;

    private static final int NEAR = 5;

    /** The scales, by their place on the ladder, of one pixel a block and of eight. */
    private static final int ONE_PIXEL = 3;

    private static final int TEXTURED = 8;

    /** The most pieces one frame works out. */
    private static final int MOST_PIECES = 192;

    /** Longer than the picture waits before it is drawn again for what has arrived. */
    private static final int REDRAW_TICKS = 4;

    private static final int WARM_RUNS = 60;

    private static double[] timed(ClientGameTestContext context, String what, Supplier<double[]> drawing) {
        double[] cost = context.computeOnClient(client -> drawing.get());
        LOGGER.info("explored map, {}: {} ms, {} drawings, {} pieces", what, cost[0], (int) cost[1], (int) cost[2]);
        return cost;
    }

    /** Draws until nothing more is to be worked out, as the frames after a change do. */
    private static void settle(ClientGameTestContext context, String what, Supplier<double[]> drawing) {
        timed(context, what + ", until whole", () -> {
            double[] all = new double[3];
            while (true) {
                double[] cost = drawing.get();
                if (cost[1] == 0) {
                    return all;
                }
                Arrays.setAll(all, i -> all[i] + cost[i]);
            }
        });
    }

    /** Logs what a frame costs once the code is warm. */
    private static void warm(ClientGameTestContext context, String what, IntFunction<double[]> drawing) {
        double[] cost = context.computeOnClient(client -> ExploredPictureProbe.warm(WARM_RUNS, drawing));
        LOGGER.info("explored map, {}, a frame: {} ms, the slowest of {} {} ms", what, cost[0], WARM_RUNS, cost[1]);
    }

    private static void expectWork(double[] cost, int drawings, int pieces, String what) {
        require(
                (int) cost[1] == drawings && (int) cost[2] == pieces,
                "%s should take %d drawings and %d pieces, it took %s"
                        .formatted(what, drawings, pieces, Arrays.toString(cost)));
    }

    /**
     * In the scan's frame every scanned cell stays, and a remembered shaft a few blocks beside the scan's plane
     * shows as an outline: with Map memory one within the cut, with Map outlines one past it too. The pod's own
     * shaft has none.
     */
    private static void aShaftBesideTheScanShows(ClientGameTestContext context) {
        // In the middle of a chunk, with all the rows of the scan in one cube.
        BlockPos origin = new BlockPos(8, -38, 8);
        GridBlocks ground =
                new GridBlocks().set(origin.east(ExploredPictureProbe.GOLD_AHEAD), Blocks.GOLD_ORE.defaultBlockState());
        for (int down = -10; down <= 10; down++) {
            ground.set(origin.above(down), Blocks.AIR.defaultBlockState());
        }
        ExploredPictureProbe probe = context.computeOnClient(client -> new ExploredPictureProbe(Level.END, 1));
        try {
            for (int step : new int[] {ONE_PIXEL, NEAR, TEXTURED}) {
                ExploredPictureProbe.Framed alone =
                        context.computeOnClient(client -> probe.framed(ground, origin, false, true, step));
                ExploredPictureProbe.Framed memory =
                        context.computeOnClient(client -> probe.framed(ground, origin, true, false, step));
                ExploredPictureProbe.Framed outlines =
                        context.computeOnClient(client -> probe.framed(ground, origin, true, true, step));
                require(alone.outlined().isEmpty(), "the pod's own shaft should have no outline: " + alone);
                require(
                        memory.outlined().equals(List.of(-ExploredPictureProbe.NEAR_OFF)),
                        "Map memory should outline the shaft 3 blocks off alone: " + memory);
                require(
                        outlines.outlined()
                                .equals(List.of(-ExploredPictureProbe.FAR_OFF, -ExploredPictureProbe.NEAR_OFF)),
                        "Map outlines should outline the shaft 5 blocks off too: " + outlines);
                require(
                        memory.orePixel() == alone.orePixel() && outlines.orePixel() == alone.orePixel(),
                        "a line covers the middle of the gold at scale " + step);
                require(
                        alone.scanUnchanged() && memory.scanUnchanged() && outlines.scanUnchanged(),
                        "the map should read as the scan does in its frame");
            }
        } finally {
            context.runOnClient(client -> probe.close());
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            context.waitTicks(20);
            aShaftBesideTheScanShows(context);
            ExploredPictureProbe side = context.computeOnClient(client -> new ExploredPictureProbe(Level.OVERWORLD, 1));
            try {
                timed(context, "taking in the whole map", () -> {
                    long start = System.nanoTime();
                    side.fill();
                    return new double[] {(System.nanoTime() - start) / 1.0e6, 0, 0};
                });
                int cubes = context.computeOnClient(client -> ExploredPictureProbe.cubes());
                require(
                        cubes >= ExploredPictureProbe.ALONG * ExploredPictureProbe.UP * ExploredPictureProbe.DEEP,
                        "the map holds only " + cubes + " cubes");
                double[] opened = timed(context, "opening, its first frame", () -> side.draw(0, 0, 0, NEAR));
                require(opened[2] <= MOST_PIECES, "one frame worked out " + opened[2] + " pieces");
                settle(context, "opening", () -> side.draw(0, 0, 0, NEAR));
                double[] pan = timed(context, "a pan of 8 blocks", () -> side.draw(8, 0, 0, NEAR));
                require(pan[2] <= ExploredPictureProbe.UP, "a small pan worked out " + pan[2] + " pieces");
                context.runOnClient(client -> side.change(OUT_OF_REACH, 1));
                context.waitTicks(REDRAW_TICKS);
                expectWork(
                        timed(context, "a cube dug out of reach of the cut", () -> side.draw(8, 0, 0, NEAR)),
                        0,
                        0,
                        "a change out of reach");
                context.runOnClient(client -> side.change(0, 2));
                context.waitTicks(REDRAW_TICKS);
                expectWork(
                        timed(context, "a cube dug in the cut", () -> side.draw(8, 0, 0, NEAR)),
                        1,
                        1,
                        "a change in the cut");
                warm(context, "a pan", i -> side.draw(8 + i, 0, 0, NEAR));
                warm(context, "a step of the cut", i -> side.draw(0, 0, i, NEAR));
                warm(context, "a step of the cut, one block a pixel", i -> side.draw(0, 0, i, 3));
                warm(context, "a step of the cut at the farthest zoom", i -> side.draw(0, 0, i, 0));
                settle(context, "the farthest zoom", () -> side.draw(0, 0, 0, 0));
                expectWork(
                        timed(context, "a pan at the farthest zoom", () -> side.draw(16, 0, 0, 0)),
                        1,
                        0,
                        "a pan over pieces that are known");
                context.runOnClient(client -> side.damaged());
            } finally {
                context.runOnClient(client -> side.close());
            }
            ExploredPictureProbe above =
                    context.computeOnClient(client -> new ExploredPictureProbe(Level.OVERWORLD, 3));
            try {
                timed(context, "from above, all depths", () -> above.drawAbove(0, NEAR));
                warm(context, "a pan from above", i -> above.drawAbove(i, NEAR));
            } finally {
                context.runOnClient(client -> above.close());
            }
        }
    }
}
