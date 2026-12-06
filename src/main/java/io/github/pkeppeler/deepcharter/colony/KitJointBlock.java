package io.github.pkeppeler.deepcharter.colony;

import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A kit pipe's joint: a flanged knuckle with an arm out of each face its state names, as a fence post has, so a run of
 * kit pipe turns (an elbow) or branches (a tee) without two straight pieces butting at a corner (#1938). The layout
 * sets the arms; like every kit block it is Company property and never changes after it is placed, so it does not
 * watch its neighbours. It uses vanilla's six {@link PipeBlock} direction properties but not {@link PipeBlock} itself,
 * which would stop skylight under it.
 */
final class KitJointBlock extends Block {
    /** The knuckle's and each arm's cross-section, in model units: the brass pipe's own ({@link ColonyKit#PIPE_BRASS}). */
    private static final double SIZE = 8;

    private final Function<BlockState, VoxelShape> shapes;

    KitJointBlock(Properties properties) {
        super(properties);
        BlockState none = stateDefinition.any();
        for (var property : PipeBlock.PROPERTY_BY_DIRECTION.values()) {
            none = none.setValue(property, false);
        }
        registerDefaultState(none);
        VoxelShape core = Block.cube(SIZE);
        Map<Direction, VoxelShape> arms = Shapes.rotateAll(Block.boxZ(SIZE, 0, 8));
        this.shapes = getShapeForEachState(state -> {
            VoxelShape shape = core;
            for (var entry : PipeBlock.PROPERTY_BY_DIRECTION.entrySet()) {
                if (state.getValue(entry.getValue())) {
                    shape = Shapes.or(
                            shape, Objects.requireNonNull(arms.get(entry.getKey()), "the arms cover every direction"));
                }
            }
            return shape;
        });
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PipeBlock.NORTH, PipeBlock.EAST, PipeBlock.SOUTH, PipeBlock.WEST, PipeBlock.UP, PipeBlock.DOWN);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes.apply(state);
    }
}
