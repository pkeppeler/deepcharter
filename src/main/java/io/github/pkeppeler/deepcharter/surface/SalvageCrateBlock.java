package io.github.pkeppeler.deepcharter.surface;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.storage.loot.LootParams;

/**
 * A Company salvage crate (art direction section 11). It breaks by hand into {@code loot_table/blocks/salvage_crate.json}. Its model is
 * drawn facing north and turned by its blockstate file, which is where the shape of the crate is a pack's to change; the block itself
 * fills the whole cell. Its {@link SurfaceBlocks#CACHE} is the layer whose deep crate it adds to its roll (#1653): set
 * only by worldgen underground, so a crate a player presses and places rolls only its own table.
 */
final class SalvageCrateBlock extends HorizontalDirectionalBlock {
    SalvageCrateBlock(Properties properties) {
        super(properties);
        registerDefaultState(
                stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(SurfaceBlocks.CACHE, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SurfaceBlocks.CACHE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel server && !oldState.is(this)) {
            LanderFall.setDown(server, pos);
        }
    }

    /** A crate can be the last thing that holds up a part of the crashed lander. */
    @Override
    protected void affectNeighborsAfterRemoval(
            BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        LanderFall.disturbed(level, pos);
    }

    /** Only {@link LanderFall} schedules one: a crate in the crashed lander comes down with it. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        LanderFall.comeDown(level, pos, state);
    }

    /** Nothing from a block that is coming down: {@link LanderFall} has dropped it. */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return LanderFall.paidOut(state, params) ? List.of() : super.getDrops(state, params);
    }
}
