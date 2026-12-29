package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.scanner.ExploredPictureProbe;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredPictureProbe.Framed;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredPictureProbe.Space;
import io.github.pkeppeler.deepcharter.layer.ZoneLook;
import io.github.pkeppeler.deepcharter.test.support.GridBlocks;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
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

    /** The middle of the shaft beside the scan's plane, ahead of the pod. */
    private static final int NEAR_SHAFT = 4;

    /** Scales, by their place on the ladder: half a pixel a block, one, two and eight. */
    private static final int HALF_PIXEL = 2;

    private static final int ONE_PIXEL = 3;
    private static final int TWO_PIXELS = 4;
    private static final int TEXTURED = 8;

    /** Cubes along and up of the ground taken in as four boxes of the best scanner side by side. */
    private static final int BOX_CUBES = 20;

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
     * In the scan's frame the memory never covers what the scan shows, and a remembered shaft beside the scan's
     * plane is an outline: with Map memory one within the cut, with Map outlines one past it too. The pod's own
     * shaft has none. Gold, and rock beside lava, lie behind a side of the near shaft, where the line would run over
     * them.
     */
    private static void aShaftBesideTheScanShows(ClientGameTestContext context, int view) {
        BlockPos origin = new BlockPos(8, -38, 8);
        ExploredPictureProbe probe = context.computeOnClient(client -> new ExploredPictureProbe(Level.END, view));
        GridBlocks ground = new GridBlocks()
                .set(probe.at(origin, NEAR_SHAFT + 1, 0, 0), Blocks.GOLD_ORE.defaultBlockState())
                .set(probe.at(origin, NEAR_SHAFT - 1, 1, 0), Blocks.GOLD_ORE.defaultBlockState())
                .set(probe.at(origin, NEAR_SHAFT + 1, -6, 1), Blocks.LAVA.defaultBlockState());
        for (int up = -10; up <= 5; up++) {
            ground.set(probe.at(origin, 0, up, 0), Blocks.AIR.defaultBlockState());
        }
        Space own = new Space(0, 0, -10, 5, 0);
        Space ownSide = new Space(0, 0, -10, 5, 1);
        List<Space> alone = List.of(own, ownSide);
        List<Space> three = List.of(
                own,
                ownSide,
                new Space(NEAR_SHAFT - 1, NEAR_SHAFT + 1, -10, 5, -3),
                new Space(-NEAR_SHAFT - 1, -NEAR_SHAFT + 1, -10, 5, -5));
        try {
            for (int step : new int[] {HALF_PIXEL, ONE_PIXEL, TWO_PIXELS, NEAR, TEXTURED}) {
                Framed without = framed(context, probe, ground, origin, alone, 0, true, step);
                require(without.outlined().isEmpty(), "the pod's own shaft should have no outline: " + without);
                expectOutlines(context, probe, ground, origin, three, 0, false, step, without, List.of(-3));
                expectOutlines(context, probe, ground, origin, three, 0, true, step, without, List.of(-5, -3));
            }
        } finally {
            context.runOnClient(client -> probe.close());
        }
    }

    /**
     * With the cut moved off the scan's plane and the frame still in it, every distance is from the scan's plane: a
     * tunnel within the cut and one past it, each going out of the frame.
     */
    private static void distancesAreFromTheScansPlane(ClientGameTestContext context) {
        BlockPos origin = new BlockPos(8, -38, 8);
        ExploredPictureProbe probe = context.computeOnClient(client -> new ExploredPictureProbe(Level.END, 1));
        GridBlocks ground = new GridBlocks();
        List<Space> tunnels = List.of(new Space(5, 40, -4, -2, 8), new Space(5, 40, 0, 2, 10));
        try {
            Framed without = framed(context, probe, ground, origin, List.of(), 4, true, NEAR);
            expectOutlines(context, probe, ground, origin, tunnels, 4, true, NEAR, without, List.of(8, 10));
            expectOutlines(context, probe, ground, origin, tunnels, 4, false, NEAR, without, List.of(8));
        } finally {
            context.runOnClient(client -> probe.close());
        }
    }

    /** The rock of each zone of layers 5 and 6 is drawn as that zone's, scanned now and remembered (#2563). */
    private static void theRockIsDrawnByItsZones(ClientGameTestContext context, int view) {
        ExploredPictureProbe probe = context.computeOnClient(client -> new ExploredPictureProbe(Level.END, view));
        try {
            for (ZoneLook.Layer layer : ZoneLook.LAYERS) {
                for (ZoneLook look : layer.zones()) {
                    BlockPos at = TestLayers.inLook(look);
                    for (boolean live : new boolean[] {true, false}) {
                        for (ZoneLook drawn : layer.zones()) {
                            require(
                                    context.computeOnClient(client -> probe.drawsRock(layer.rock(), at, drawn, live))
                                            == (drawn == look),
                                    "view %d, the rock of %s, %s: is it drawn as %s's?"
                                            .formatted(view, look, live ? "scanned" : "remembered", drawn));
                        }
                    }
                }
            }
        } finally {
            context.runOnClient(client -> probe.close());
        }
    }

    private static Framed framed(
            ClientGameTestContext context,
            ExploredPictureProbe probe,
            GridBlocks ground,
            BlockPos origin,
            List<Space> spaces,
            int cut,
            boolean outlines,
            int step) {
        return context.computeOnClient(client -> probe.framed(ground, origin, spaces, cut, outlines, step));
    }

    /** Holds the outlines to {@code expected}, and what the scan shows to the drawing {@code without} the memory. */
    private static void expectOutlines(
            ClientGameTestContext context,
            ExploredPictureProbe probe,
            GridBlocks ground,
            BlockPos origin,
            List<Space> spaces,
            int cut,
            boolean outlines,
            int step,
            Framed without,
            List<Integer> expected) {
        Framed with = framed(context, probe, ground, origin, spaces, cut, outlines, step);
        require(
                with.outlined().equals(expected),
                "at scale %d, Map outlines %s, the outlines should be %s, they are %s"
                        .formatted(step, outlines, expected, with.outlined()));
        for (int i = 0; i < with.middles().size(); i++) {
            // Up to 2 pixels a block a line covers the cell it is on, so there it may lie on plain rock alone.
            boolean mayCover = step <= TWO_PIXELS && with.rock().get(i);
            require(
                    mayCover || with.middles().get(i).equals(without.middles().get(i)),
                    "at scale %d the memory covers the middle of the scan's cell %d".formatted(step, i));
        }
    }

    /**
     * Ground known through and through, as a scanner that reads all round the pod leaves it (#2291): a drawing works
     * out the same pieces as on the sheets of a lesser one.
     */
    private static void theBestScannersGround(ClientGameTestContext context, ExploredPictureProbe side) {
        timed(context, "taking in the ground of four boxes", () -> {
            long start = System.nanoTime();
            side.fillAllRound(BOX_CUBES);
            return new double[] {(System.nanoTime() - start) / 1.0e6, 0, 0};
        });
        context.waitTicks(REDRAW_TICKS);
        double[] opened = timed(context, "a box, its first frame", () -> side.draw(0, 0, 0, TWO_PIXELS));
        require(opened[2] <= MOST_PIECES, "one frame over a box worked out " + opened[2] + " pieces");
        settle(context, "a box", () -> side.draw(0, 0, 0, TWO_PIXELS));
        expectWork(
                timed(context, "a pan over a box", () -> side.draw(1, 0, 0, TWO_PIXELS)),
                1,
                0,
                "a pan over a box that is known");
        warm(context, "a step of the cut through a box", i -> side.draw(0, 0, i, TWO_PIXELS));
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            context.waitTicks(20);
            aShaftBesideTheScanShows(context, 1);
            aShaftBesideTheScanShows(context, 2);
            distancesAreFromTheScansPlane(context);
            theRockIsDrawnByItsZones(context, 1);
            theRockIsDrawnByItsZones(context, 2);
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
                theBestScannersGround(context, side);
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
