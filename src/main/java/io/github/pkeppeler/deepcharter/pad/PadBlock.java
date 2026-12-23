package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.pod.DrillProof;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The pad plate: a flat steel plate on the floor, which nothing snags on. It is set on a solid block and stays when
 * that block goes, so digging under it takes nothing from its owner.
 */
public final class PadBlock extends Block implements DrillProof {
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 2, 16);

    PadBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos below = pos.below();
        return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    /** No drill takes it: a pod boring sideways stops at it, as at a plinth with a find on it. */
    @Override
    public boolean drillProof(BlockGetter level, BlockPos pos) {
        return true;
    }
}
