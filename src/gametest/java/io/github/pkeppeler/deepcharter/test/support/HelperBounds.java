package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Fails a server GameTest that sets a block through its helper outside its own structure (#1889): the runner reuses
 * one grid for every batch and clears only each test's structure, so a stray block lands in a later batch's test.
 * Called by {@code GameTestHelperBoundsMixin}. Writes straight to the level are not checked: {@code TestSites} guards
 * the far sites.
 */
public final class HelperBounds {
    private HelperBounds() {}

    /** Throws if {@code relative} lies outside the structure of {@code helper}'s test. */
    public static void requireInside(GameTestHelper helper, BlockPos relative, BlockState state) {
        boolean inside = helper.getBounds().contains(Vec3.atCenterOf(helper.absolutePos(relative)));
        if (!inside) {
            throw failure(
                    helper,
                    "setBlock(%s, %s) is outside the test's structure %s: the runner never clears it, so it lands in a"
                            + " later batch's test; keep the write inside, or give the test a structure large enough",
                    relative,
                    state,
                    helper.getRelativeBounds());
        }
    }
}
