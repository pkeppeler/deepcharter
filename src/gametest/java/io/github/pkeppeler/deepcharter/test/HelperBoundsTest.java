package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.test.support.HelperBounds;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

/**
 * Server GameTests for #1889's guard ({@link HelperBounds}): a helper {@code setBlock} one cell past the test's
 * structure fails the test, naming the position, and one on the last cell inside does not. Every exempt prefix still
 * names a registered test, so a class that is fixed cannot stay exempt.
 */
public class HelperBoundsTest {
    /**
     * The last cell inside along X is set; the next one is refused before it is written. Caught: a guard that stops
     * throwing (an unresolvable mixin target fails the launch, but a check that passes everything does not), and one
     * off by a cell.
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

    /** Every exempt prefix is the start of a registered test's id. Caught: a fixed or renamed class left exempt. */
    @GameTest
    public void everyExemptPrefixNamesARegisteredTest(GameTestHelper helper) {
        List<String> tests =
                helper.getLevel().registryAccess().lookupOrThrow(Registries.TEST_INSTANCE).keySet().stream()
                        .map(id -> id.getPath())
                        .toList();
        List<String> stale = HelperBounds.LEAKS.stream()
                .filter(prefix -> tests.stream().noneMatch(test -> test.startsWith(prefix)))
                .sorted()
                .toList();
        expect(helper, stale.isEmpty(), "exempt prefixes that name no registered test, drop them: %s", stale);
        helper.succeed();
    }
}
