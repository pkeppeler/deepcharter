package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.test.support.BlockingLoads;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LateChunk;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Server GameTests for {@link LoadedBlocks} (#2584): what "loaded" says of a chunk asked for and not made yet. */
public class LoadedBlocksTest {
    /** The west edge of the chunk that comes late, and its north edge. */
    private static final int LATE = 400000;

    @GameTest(environment = CampaignEnvironments.A, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 20)
    public void aChunkThatIsAskedForAndNotMadeYetReadsAsAirAndIsNotWaitedFor(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        LoadedBlocks blocks = new LoadedBlocks(level);
        BlockPos rock = new BlockPos(LATE + 8, TestLayers.worldY(1, 0), LATE + 8);
        LateChunk.ask(helper, level, LATE >> 4, LATE >> 4);

        BlockingLoads.arm(helper.getBounds());
        boolean loaded = LoadedBlocks.isLoaded(level, rock);
        boolean changes = blocks.canChange(rock);
        BlockState read = blocks.getBlockState(rock);
        boolean dry = blocks.getFluidState(rock).isEmpty();
        List<BlockingLoads.Load> waits = BlockingLoads.disarm(helper.getBounds());

        expect(helper, waits.isEmpty(), "reading a chunk that is not made yet held the server for %s", waits);
        expect(helper, !loaded && !changes, "it is not there: loaded %s, canChange %s", loaded, changes);
        expect(helper, read.isAir() && dry, "it reads as air, it read %s", read);

        FarChunks.whenBlocksLoaded(helper, List.of(new FarChunks.At(level, LATE >> 4, LATE >> 4)), () -> {
            expect(
                    helper,
                    LoadedBlocks.isLoaded(level, rock)
                            && !blocks.getBlockState(rock).isAir(),
                    "once it is made its rock is there, at %s it reads %s",
                    rock.toShortString(),
                    blocks.getBlockState(rock));
            helper.succeed();
        });
    }
}
