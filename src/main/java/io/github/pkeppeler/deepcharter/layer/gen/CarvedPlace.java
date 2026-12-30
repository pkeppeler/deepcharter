package io.github.pkeppeler.deepcharter.layer.gen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * One of the places that a feature of layer 7 cuts (#2813): the middle of its floor, its lowest open row, and the way
 * along it.
 */
public record CarvedPlace(BlockPos middle, Direction along) {
    /** The way across it: to the Watching Wall's rough side, away from the eyes. */
    public Direction across() {
        return along == Direction.EAST ? Direction.SOUTH : Direction.EAST;
    }
}
