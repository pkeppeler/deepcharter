package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * One block of a crystal thread (#2563). A pulse of light runs down the whole thread, {@link #SPAN} blocks from one
 * pulse to the next: the {@link #PHASE} of a block is its height's place in that span, and each phase draws the same
 * animated texture a step later than the one above it. So nothing ticks, and a thread that is cut or built on keeps
 * time with the rest. The light it gives stays put, on the one block in a span that has phase 0: a light that moved
 * would be a block update for every step of every pulse.
 */
public final class CrystalThreadBlock extends Block {
    /** Blocks from one pulse to the next. */
    public static final int SPAN = 8;

    public static final IntegerProperty PHASE = IntegerProperty.create("phase", 0, SPAN - 1);

    private static final VoxelShape SHAPE = Block.box(5, 0, 5, 11, 16, 11);

    CrystalThreadBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(PHASE, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PHASE);
    }

    /** The thread as it hangs at height {@code y}: the phase counts down the thread. */
    public BlockState at(int y) {
        return defaultBlockState().setValue(PHASE, Math.floorMod(-y, SPAN));
    }

    static int light(BlockState state) {
        return state.getValue(PHASE) == 0 ? LayerTuning.DEFAULT.threadLight() : 0;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return at(context.getClickedPos().getY());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
