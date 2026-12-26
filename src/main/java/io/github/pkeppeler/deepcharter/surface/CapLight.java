package io.github.pkeppeler.deepcharter.surface;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * How far under its cap's glowing gills a cell of a parasol's stem is (#1329). The client draws the stem in the light
 * the cap casts down it by this; the rule lives here so a server GameTest can check it on a real level. Nothing on the
 * server reads it: it is no light in the world.
 */
public final class CapLight {
    private CapLight() {}

    /**
     * The rows from the stem cell at {@code pos} up to the gills its stem holds, 1 for the cell right under them, or 0
     * where none are within {@code reach} rows: the way up goes through the stem alone, a cell aside where it leans, so
     * a stump whose cap is gone is in no light.
     */
    public static int rowsUnderGills(BlockGetter level, BlockPos pos, int reach) {
        BlockPos at = pos;
        for (int rows = 1; rows <= reach; rows++) {
            BlockPos up = at.above();
            if (!holds(level.getBlockState(up))) {
                up = aside(level, at);
                if (up == null) {
                    return 0;
                }
            }
            if (gills(level.getBlockState(up))) {
                return rows;
            }
            at = up;
        }
        return 0;
    }

    /** The next cell up over a stem cell beside {@code at}, where the stem steps aside, or null if there is none. */
    private static @Nullable BlockPos aside(BlockGetter level, BlockPos at) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos beside = at.relative(side);
            if (stem(level.getBlockState(beside)) && holds(level.getBlockState(beside.above()))) {
                return beside.above();
            }
        }
        return null;
    }

    private static boolean holds(BlockState state) {
        return stem(state) || gills(state);
    }

    private static boolean gills(BlockState state) {
        return state.is(GiantFungusBlocks.PARASOL_GILLS);
    }

    private static boolean stem(BlockState state) {
        return state.is(GiantFungusBlocks.PARASOL_STEM) || state.is(GiantFungusBlocks.PARASOL_RING);
    }
}
