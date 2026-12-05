package io.github.pkeppeler.deepcharter.pod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;

/**
 * A block a pod's drill refuses while it holds what must not be lost, though a hand of the right kind may break it
 * when empty: a find set's plinth with a find on it (#1878). The drill's slab is then refused whole, as for an
 * unbreakable block.
 */
public interface DrillProof {
    /** Whether the drill must leave the block at {@code pos} as it is now. */
    boolean drillProof(BlockGetter level, BlockPos pos);
}
