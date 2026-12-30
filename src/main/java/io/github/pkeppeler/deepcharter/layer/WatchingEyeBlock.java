package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * An eye in the bone of layer 7's Watching Wall (#2813), or a part of a great one, {@value #ACROSS} blocks each way.
 * Whether it is open is no state of the block and nothing ticks: an eye is open while no block light reaches the cell
 * before it ({@link #isOpen}), which the crew's lamps bring and take away. A client meshes a section again when its
 * light changes, so the eye shuts as the light comes and opens as it goes. It gives no light itself, or it would shut
 * by its own.
 */
public final class WatchingEyeBlock extends HorizontalDirectionalBlock {
    /** Blocks each way that a great eye covers. */
    public static final int ACROSS = 3;

    /** A small eye. */
    public static final int SMALL = 0;

    /** {@link #SMALL}, or the part of a great eye, from 1, row by row from the top left as one sees it. */
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, ACROSS * ACROSS);

    /** The side it looks to. */
    public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;

    WatchingEyeBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(
                stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, SMALL));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART);
    }

    /** Whether the eye {@code state} at {@code pos} is open: no light of anybody's falls on it. */
    @ReadsLight
    public static boolean isOpen(BlockAndLightGetter level, BlockPos pos, BlockState state) {
        return level.getBrightness(LightLayer.BLOCK, pos.relative(state.getValue(FACING))) == 0;
    }
}
