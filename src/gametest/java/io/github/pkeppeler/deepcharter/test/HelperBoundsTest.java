package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.test.support.HelperBounds;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server GameTests for #1889's guard ({@link HelperBounds}): a helper {@code setBlock} one cell past the test's
 * structure fails the test, naming the position, and one on the last cell inside does not; so does a
 * {@code placeAt} that would place past it.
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
        expectRefused(helper, "setBlock", past, () -> helper.setBlock(past, Blocks.STONE));
        helper.succeed();
    }

    /**
     * {@code placeAt} places through the item, not {@code setBlock}, so the guard checks it on its own: a click on the
     * last cell's face that would place one past the structure is refused before the item is used, and the cell
     * there is left as it was. Caught: a guard that covers only {@code setBlock}.
     */
    @GameTest
    public void aHelperPlaceAtPastTheStructureFails(GameTestHelper helper) {
        int size = (int) helper.getRelativeBounds().getXsize();
        BlockPos lastInside = new BlockPos(size - 1, 1, 0);
        BlockPos past = lastInside.east();
        MockPlayer mock = MockPlayers.join(helper, "bounds-placer");
        try {
            ItemStack stone = new ItemStack(Items.STONE);
            mock.player().setItemInHand(InteractionHand.MAIN_HAND, stone);
            BlockState before = helper.getBlockState(past);
            expectRefused(
                    helper, "placeAt", past, () -> helper.placeAt(mock.player(), stone, lastInside, Direction.EAST));
            expect(
                    helper,
                    helper.getBlockState(past) == before,
                    "the refused placeAt changed %s from %s to %s",
                    past,
                    before,
                    helper.getBlockState(past));
        } finally {
            mock.leave();
        }
        helper.succeed();
    }

    private static void expectRefused(GameTestHelper helper, String call, BlockPos past, Runnable write) {
        String message = null;
        try {
            write.run();
        } catch (GameTestException refused) {
            message = refused.getDescription().getString();
        }
        if (message == null) {
            throw failure(helper, "%s at %s, one past the structure, was not refused", call, past);
        }
        expect(
                helper,
                message.contains(past.toString()) && message.contains("outside the test's structure"),
                "the refusal of %s should name %s, got: %s",
                call,
                past,
                message);
    }
}
