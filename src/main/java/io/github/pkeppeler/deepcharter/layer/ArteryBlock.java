package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * The wall of an artery (#2717): solid rock with still lava behind it, which stands in a river of layer 6's Arteries
 * and runs up through its hall's roof into the rock. The beat runs down it as a pulse runs down a {@link
 * CrystalThreadBlock}: the {@link #PHASE} of a block is its height's place in {@link #SPAN} blocks, and each phase
 * draws the same animated texture a step later than the one above it. So nothing ticks and no light changes.
 */
public final class ArteryBlock extends Block {
    /** Blocks from one pulse to the next. */
    public static final int SPAN = 8;

    public static final IntegerProperty PHASE = IntegerProperty.create("phase", 0, SPAN - 1);

    ArteryBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(PHASE, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PHASE);
    }

    /** The wall as it stands at height {@code y}: the phase counts down the artery. */
    public BlockState at(int y) {
        return defaultBlockState().setValue(PHASE, Math.floorMod(-y, SPAN));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return at(context.getClickedPos().getY());
    }
}
