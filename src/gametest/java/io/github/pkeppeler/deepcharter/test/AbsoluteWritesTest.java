package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server GameTests for #1970's guard ({@link AbsoluteWrites}): a block a test sets straight on the level outside its
 * structure, and leaves changed, is named in the failure the test would end with; put back, it is not; and
 * {@link AbsoluteWrites#restoreOnFinish} puts it back itself. Each reads the verdict the runner would act on when the
 * test succeeds, then leaves the world as it found it, so the test itself passes.
 */
public class AbsoluteWritesTest {
    /**
     * A block one past the structure, set through the level and left, is named with what the world had there and how
     * to put it back; once put back, nothing is named. Caught: a guard that stops recording, one that checks only the
     * helper's writes, and one that keeps failing a block put back.
     */
    @GameTest
    public void aBlockLeftOutsideTheStructureIsNamed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos past = past(helper);
        BlockState before = level.getBlockState(past);
        GameTestInfo info = MockPlayers.testInfo(helper);
        level.setBlock(past, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        Optional<String> leaks = AbsoluteWrites.leaks(info);
        level.setBlock(past, before, Block.UPDATE_CLIENTS);
        String place = "(%s, %s, %s)".formatted(past.getX(), past.getY(), past.getZ());
        expect(
                helper,
                leaks.isPresent()
                        && leaks.get().contains(place)
                        && leaks.get().contains("now Block{minecraft:stone}")
                        && leaks.get().contains("TestCleanups.onFinish"),
                "a stone left at %s should be named with how to put it back, got: %s",
                place,
                leaks);
        Optional<String> afterPutBack = AbsoluteWrites.leaks(info);
        expect(helper, afterPutBack.isEmpty(), "the stone was put back, yet the guard named: %s", afterPutBack);
        helper.succeed();
    }

    /**
     * A block put back in a {@code finally} after {@code succeed()} is back before the runner judges: this test passes
     * only if the guard judges once the tick's test code has unwound. Caught: a guard that judges inside
     * {@code succeed()}, which failed ScannerTiersTest's scenes, put back the same way.
     */
    @GameTest
    public void aBlockPutBackAfterSucceedPasses(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos past = past(helper);
        BlockState before = level.getBlockState(past);
        level.setBlock(past, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        try {
            helper.succeed();
        } finally {
            level.setBlock(past, before, Block.UPDATE_CLIENTS);
        }
    }

    /**
     * A block written inside the structure through the level is the runner's to clear, so it is not named. Caught: a
     * guard that judges every write, which would fail every test that builds in its own structure.
     */
    @GameTest
    public void aBlockInsideTheStructureIsNotNamed(GameTestHelper helper) {
        helper.getLevel()
                .setBlock(
                        helper.absolutePos(new BlockPos(1, 1, 1)),
                        Blocks.STONE.defaultBlockState(),
                        Block.UPDATE_CLIENTS);
        Optional<String> leaks = AbsoluteWrites.leaks(MockPlayers.testInfo(helper));
        expect(helper, leaks.isEmpty(), "a block inside the structure was named: %s", leaks);
        helper.succeed();
    }

    /**
     * After {@code restoreOnFinish}, ending the watch as the runner does once the test succeeds ({@code settle}) puts
     * the block back as it was, though it was written over twice, and finds nothing left. Caught: a put-back that
     * restores the last state written instead of the first one seen, and a settle that forgets to put back.
     */
    @GameTest
    public void restoreOnFinishPutsTheBlockBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos past = past(helper);
        BlockState before = level.getBlockState(past);
        AbsoluteWrites.restoreOnFinish(helper);
        level.setBlock(past, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(past, Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_CLIENTS);
        Optional<String> leaks = AbsoluteWrites.settle(MockPlayers.testInfo(helper));
        expect(helper, leaks.isEmpty(), "restoreOnFinish left: %s", leaks);
        expect(
                helper,
                level.getBlockState(past) == before,
                "restoreOnFinish put %s at %s, the world had %s",
                level.getBlockState(past),
                past,
                before);
        helper.succeed();
    }

    /** The block one past the structure along X, at its first row: in the gap the runner leaves between tests. */
    private static BlockPos past(GameTestHelper helper) {
        int size = (int) helper.getRelativeBounds().getXsize();
        return helper.absolutePos(new BlockPos(size, 1, 0));
    }
}
