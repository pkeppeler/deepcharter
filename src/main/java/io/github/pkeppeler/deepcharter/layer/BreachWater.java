package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;

/**
 * The water over layer 4's floor crust stays there (#2563, ADR 0286): no fluid crosses the plane on top of the crust's
 * rows, down or up. So an opened breach is a hole with the Basin's water hanging over it like a ceiling. The shaft
 * under it stays dry however the hole was made and whoever goes through, and the Basin loses nothing.
 *
 * <p>The rule is the plane's alone: no block, no state and no tick, so a hole is dry on the tick it opens. A fluid that
 * is let out under the plane, from a bucket or a cut in the rock, flows there as anywhere.
 */
public final class BreachWater {
    /** The lowest row the Basin's water stands in: the one on top of the crust. */
    public static final int LOWEST_WET = CampaignBands.LAYER_4.minY() + CampaignBands.crustRows();

    private BreachWater() {}

    /** Whether the plane keeps a fluid at one of {@code from} and {@code to}, two neighbours, out of the other. */
    public static boolean holdsBack(BlockGetter level, BlockPos from, BlockPos to) {
        return Math.max(from.getY(), to.getY()) == LOWEST_WET
                && Math.min(from.getY(), to.getY()) == LOWEST_WET - 1
                && level instanceof Level world
                && LayerChain.isCampaign(world);
    }
}
