package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.test.support.BlockingLoads;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LateChunk;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Server GameTest for a stalk that falls at the edge of ground that is on its way (#2584). */
public class LateStalkTest {
    /** The west edge of the stalk's chunk, and its north edge. The chunk east of it comes late. */
    private static final int EDGE = 401600;

    private static final int CHUNK = EDGE >> 4;

    /** In the air, well over the flat ground. */
    private static final BlockPos FOOT = new BlockPos(EDGE + 14, 100, EDGE + 8);

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** A trunk of four blocks one column short of the chunk's edge, and a shelf on its top that runs over the edge. */
    private static final List<BlockPos> STALK = List.of(
            FOOT,
            FOOT.above(),
            FOOT.above(2),
            FOOT.above(3),
            FOOT.above(3).east(),
            FOOT.above(3).east(2),
            FOOT.above(3).east(3));

    @GameTest(maxTicks = 4 * FarChunks.AWAIT_BUDGET_TICKS)
    public void aStalkFelledBesideGroundThatIsOnItsWayLeavesNothingInTheAirThere(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Block stalk =
                BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "great_stalk"));
        boolean[] ticking = {false};
        FarChunks.Deadline[] by = {null};
        FarChunks.awaitEntityTicking(helper, level, FOOT, () -> ticking[0] = true);
        helper.startSequence()
                .thenWaitUntil(() -> expect(helper, ticking[0], "the stalk's chunk does not tick yet"))
                .thenExecute(() -> {
                    level.setBlock(FOOT.below(), Blocks.STONE.defaultBlockState(), FLAGS);
                    STALK.forEach(pos -> level.setBlock(pos, stalk.defaultBlockState(), FLAGS));
                    FarChunks.release(helper, level, CHUNK, CHUNK);
                    by[0] = FarChunks.deadline();
                })
                .thenWaitUntil(() -> {
                    boolean gone = LateChunk.isGone(level, CHUNK, CHUNK) && LateChunk.isGone(level, CHUNK + 1, CHUNK);
                    by[0].await(helper, level, gone, () -> "the stalk's chunks were not let go");
                    // await-ok: a throw in thenWaitUntil only asks again on the next tick
                    expect(helper, gone, "the stalk's chunks are still in memory");
                })
                .thenExecute(() -> by[0] = FarChunks.deadline())
                .thenWaitUntil(() -> {
                    boolean alone = LateChunk.loadAlone(level, CHUNK, CHUNK);
                    by[0].await(helper, level, alone, () -> "the stalk's own chunk did not load");
                    // await-ok: a throw in thenWaitUntil only asks again on the next tick
                    expect(helper, alone, "the stalk's own chunk is not there yet");
                })
                // It runs in the same tick, while the ticket that holds the stalk's chunk alone lasts.
                .thenExecute(() -> {
                    LateChunk.ask(helper, level, CHUNK + 1, CHUNK);
                    BlockingLoads.arm(helper.getBounds());
                    level.setBlock(FOOT, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    List<BlockingLoads.Load> waits = BlockingLoads.disarm(helper.getBounds());
                    expect(helper, waits.isEmpty(), "felling the stalk held the server for %s", waits);
                })
                .thenExecute(() -> by[0] = FarChunks.deadline())
                .thenWaitUntil(() -> {
                    boolean here = level.getChunkSource().getChunkNow(CHUNK, CHUNK) != null
                            && level.getChunkSource().getChunkNow(CHUNK + 1, CHUNK) != null;
                    boolean fell = here
                            && STALK.stream()
                                    .allMatch(pos -> level.getBlockState(pos).isAir());
                    by[0].await(
                            helper, level, fell, () -> "a piece of the stalk stayed in the air: " + left(level, here));
                    // await-ok: a throw in thenWaitUntil only asks again on the next tick
                    expect(helper, fell, "the stalk has not all fallen yet");
                })
                .thenSucceed();
    }

    private static List<String> left(ServerLevel level, boolean here) {
        return here
                ? STALK.stream()
                        .filter(pos -> !level.getBlockState(pos).isAir())
                        .map(BlockPos::toShortString)
                        .toList()
                : List.of("its chunks are not there");
    }
}
