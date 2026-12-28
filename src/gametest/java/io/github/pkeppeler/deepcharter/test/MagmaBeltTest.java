package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.layer.CheckpointSites;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Layer 6, the Magma Belt (#2717), as it generates: what each zone is made of, and that its lava lies still. */
public class MagmaBeltTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(MagmaBeltTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int LAYER = 6;

    /** The sample: this many chunks a side, with a ring round it loaded too, so every neighbour is decorated. */
    private static final int CHUNKS = 6;

    private static final int CORNER = 2200;

    /** The lava of the hall's floor channel lies as still as the rivers. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 2_000)
    public void checkpointsLavaHasNowhereToFlow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos middle = CheckpointSites.middle(level).orElseThrow();
        List<ChunkPos> hall = Checkpoint.chunks(middle);
        ChunkPos low = hall.getFirst();
        ChunkPos high = hall.getLast();
        List<FarChunks.At> chunks = FarChunks.rect(level, low.x() - 1, low.z() - 1, high.x() + 1, high.z() + 1);
        FarChunks.whenBlocksLoaded(helper, chunks, () -> {
            LayerChain.Band band = TestLayers.band(level, LAYER);
            for (BlockPos pos : BlockPos.betweenClosed(
                    low.getMinBlockX(),
                    band.minY(),
                    low.getMinBlockZ(),
                    high.getMaxBlockX(),
                    band.maxY(),
                    high.getMaxBlockZ())) {
                if (level.getFluidState(pos).is(Fluids.LAVA)) {
                    expect(helper, looseFaces(level, pos) == 0, "the lava at %s could flow", pos);
                    expect(
                            helper,
                            !level.getFluidTicks().hasScheduledTick(pos, Fluids.LAVA),
                            "the lava at %s waits to flow",
                            pos);
                }
            }
            long channel = BlockPos.betweenClosedStream(middle.offset(-20, -6, 5), middle.offset(-4, -4, 12))
                    .filter(pos -> level.getFluidState(pos).isSource())
                    .count();
            expect(helper, channel == 17 * 3 * 8, "the hall's channel has %s blocks of lava", channel);
            helper.succeed();
        });
    }

    /** Sides and the underside of the lava at {@code pos} that it could run into. */
    private static int looseFaces(ServerLevel level, BlockPos pos) {
        int loose = 0;
        for (Direction way : Direction.values()) {
            BlockPos beside = pos.relative(way);
            if (way != Direction.UP
                    && level.getBlockState(beside).canBeReplaced(Fluids.LAVA)
                    && level.getFluidState(beside).isEmpty()) {
                loose++;
            }
        }
        return loose;
    }

    /**
     * No source of the layer has a side or an underside that lava could run into, so nothing can wake one but a cut,
     * and no fluid tick waits in the layer.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 2_000)
    public void theLavaHasNowhereToFlow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<FarChunks.At> chunks = FarChunks.rect(level, CORNER - 1, CORNER - 1, CORNER + CHUNKS, CORNER + CHUNKS);
        FarChunks.whenBlocksLoaded(helper, chunks, () -> {
            LayerChain.Band band = TestLayers.band(level, LAYER);
            int[] cells = new int[3];
            int[] open = new int[3];
            int[] lava = new int[3];
            int[] surface = new int[3];
            int[] artery = new int[3];
            int loose = 0;
            int waiting = 0;
            BlockPos first = BlockPos.ZERO;
            int side = CHUNKS * 16;
            for (BlockPos pos : BlockPos.betweenClosed(
                    CORNER * 16,
                    band.minY(),
                    CORNER * 16,
                    CORNER * 16 + side - 1,
                    band.maxY(),
                    CORNER * 16 + side - 1)) {
                int zone = Zones.index(band, pos.getY());
                BlockState state = level.getBlockState(pos);
                cells[zone]++;
                open[zone] += state.isAir() ? 1 : 0;
                artery[zone] += state.is(LayerBlocks.ARTERY) ? 1 : 0;
                if (!state.getFluidState().is(Fluids.LAVA)) {
                    continue;
                }
                lava[zone]++;
                // Only the lava of this ground: other tests have water of their own in the level.
                waiting += level.getFluidTicks().hasScheduledTick(pos, Fluids.LAVA) ? 1 : 0;
                surface[zone] += level.getBlockState(pos.above()).isAir() ? 1 : 0;
                int faces = looseFaces(level, pos);
                first = loose == 0 && faces > 0 ? pos.immutable() : first;
                loose += faces;
            }
            for (int zone = 0; zone < 3; zone++) {
                LOGGER.info(
                        "[magma] zone {}: {}% open, {} lava a chunk, {} of it under air, {} artery wall a chunk",
                        zone,
                        Math.round(1000.0 * open[zone] / cells[zone]) / 10.0,
                        lava[zone] / (CHUNKS * CHUNKS),
                        surface[zone] / (CHUNKS * CHUNKS),
                        artery[zone] / (CHUNKS * CHUNKS));
            }
            expect(helper, loose == 0, "%s faces of still lava could flow, the first at %s", loose, first);
            // The Crust's rock alone holds under 0.5% lava, some 100 a chunk: the rest is blisters.
            expect(helper, lava[0] / (CHUNKS * CHUNKS) > 150, "the Cinder Crust holds no blister: %s lava", lava[0]);
            expect(helper, surface[1] > 0, "the Arteries hold no river in the sample");
            expect(helper, waiting == 0, "%s cells of still lava wait to flow", waiting);
            helper.succeed();
        });
    }
}
