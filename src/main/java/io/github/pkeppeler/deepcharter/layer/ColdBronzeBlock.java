package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * The bronze of the figures in layer 7's Old Furnaces (#2813). Where it was handled, on the arms, the hands and the rim
 * of the mouth, it is {@link #WORN} and is drawn a little lighter, so that a pod's lamp finds the shape. It gives no
 * light.
 */
public final class ColdBronzeBlock extends Block {
    public static final BooleanProperty WORN = BooleanProperty.create("worn");

    ColdBronzeBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(WORN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WORN);
    }
}
