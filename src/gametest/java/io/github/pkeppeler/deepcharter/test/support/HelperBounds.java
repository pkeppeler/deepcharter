package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;

/**
 * Fails a server GameTest whose helper writes a block outside its own structure (#1889): the runner reuses one grid
 * for every batch and clears only each test's structure, so a stray block lands in a later batch's test. Called by
 * {@code GameTestHelperBoundsMixin} for every helper method that writes a block. The position alone decides: no test
 * is exempt, which {@code tools/tests/test_helper_bounds_shape.py} pins. A write straight to the level is checked when
 * the test ends: {@link AbsoluteWrites} fails a block left changed outside the structure.
 */
public final class HelperBounds {
    private HelperBounds() {}

    /** Throws if {@code relative}, where {@code helper} would write {@code what}, lies outside its test's structure. */
    public static void requireInside(GameTestHelper helper, BlockPos relative, Object what) {
        boolean inside = helper.getBounds().contains(Vec3.atCenterOf(helper.absolutePos(relative)));
        if (!inside) {
            throw failure(
                    helper,
                    "writing %s at %s is outside the test's structure %s: the runner never clears it, so it lands in a"
                            + " later batch's test; keep the write inside, or give the test a structure large enough",
                    what,
                    relative,
                    helper.getRelativeBounds());
        }
    }
}
