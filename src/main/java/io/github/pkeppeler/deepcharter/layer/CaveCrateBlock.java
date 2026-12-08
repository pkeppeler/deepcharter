package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * A deep crate (#1653): the Company's steel crate, set on the floor of a crate cave. It breaks by hand into {@code
 * loot_table/blocks/cave_crate.json}, which rolls the table of its {@link #LAYER}, so a deeper crate holds better. The
 * crate cave feature sets the layer it places in; a placed one keeps layer 1.
 */
public final class CaveCrateBlock extends HorizontalDirectionalBlock {
    /** The deepest layer with crate caves (layer 4, #2162). */
    public static final int DEEPEST_LAYER = 4;

    /** The layer whose crate table the crate rolls: the layers that have crate caves. */
    public static final IntegerProperty LAYER = IntegerProperty.create("layer", 1, DEEPEST_LAYER);

    CaveCrateBlock(Properties properties) {
        super(properties);
        registerDefaultState(
                stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LAYER, 1));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LAYER);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    /** The crate as a crate cave of {@code layer} places it, facing {@code facing}. */
    public BlockState in(int layer, Direction facing) {
        return defaultBlockState().setValue(LAYER, layer).setValue(FACING, facing);
    }
}
