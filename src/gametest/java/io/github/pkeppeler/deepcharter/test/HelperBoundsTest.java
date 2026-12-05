package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.test.support.HelperBounds;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

/**
 * Server GameTests for #1889's guard ({@link HelperBounds}): a helper {@code setBlock} one cell past the test's
 * structure fails the test, naming the position, and one on the last cell inside does not. That every exempt prefix
 * still names a test class is checked by {@code tools/tests/test_helper_bounds_leaks.py}, since a CI shard registers
 * only its own tests.
 */
public class HelperBoundsTest {
    /**
     * The last cell inside along X is set; the next one is refused before it is written. Caught: a guard that stops
     * throwing, and one off by a cell.
     */
    @GameTest
    public void aHelperSetBlockPastTheStructureFails(GameTestHelper helper) {
        int size = (int) helper.getRelativeBounds().getXsize();
        BlockPos inside = new BlockPos(size - 1, 1, 0);
        BlockPos past = new BlockPos(size, 1, 0);
        helper.setBlock(inside, Blocks.STONE);
        expect(helper, helper.getBlockState(inside).is(Blocks.STONE), "the last cell inside, %s, was not set", inside);
        String message = null;
        try {
            helper.setBlock(past, Blocks.STONE);
        } catch (GameTestException refused) {
            message = refused.getDescription().getString();
        }
        if (message == null) {
            throw failure(helper, "setBlock at %s, one past the structure, was not refused", past);
        }
        expect(
                helper,
                message.contains(past.toString()) && message.contains("outside the test's structure"),
                "the refusal should name %s, got: %s",
                past,
                message);
        helper.succeed();
    }
}
