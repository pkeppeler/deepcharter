package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * The crystal of layer 5 (#2563): light passes it, and a face against another block of it is not drawn, so a spire or a
 * geode's lining reads as one crystal.
 *
 * <p>{@link #GROWN} says that worldgen grew it into open space, as a spire does, and not into rock. It looks the same:
 * only the features that ask where a cave was open read it, so that they answer alike before and after a neighbour
 * chunk has grown its spires.
 */
public final class LatticeCrystalBlock extends HalfTransparentBlock {
    public static final BooleanProperty GROWN = BooleanProperty.create("grown");

    LatticeCrystalBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(GROWN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(GROWN);
    }

    /** Whether {@code state} is crystal that stands where a cave was open. */
    public static boolean isGrown(BlockState state) {
        return state.getBlock() instanceof LatticeCrystalBlock && state.getValue(GROWN);
    }
}
