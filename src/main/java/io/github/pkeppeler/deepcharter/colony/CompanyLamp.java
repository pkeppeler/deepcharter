package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A caged sodium lamp, the Company's light (art direction section 8). Lit ({@link TextureProperties#ACTIVE}) it gives full block
 * light and its glass glows; dark, it gives none. It is placed lit; whoever builds with it sets the state.
 */
public final class CompanyLamp extends Block {
    /** A lit lamp's block light. */
    private static final int LIGHT = 15;

    private static final VoxelShape SHAPE = Block.box(4, 0, 4, 12, 15, 12);

    public CompanyLamp(Properties properties) {
        super(properties.lightLevel(state -> state.getValue(TextureProperties.ACTIVE) ? LIGHT : 0));
        registerDefaultState(stateDefinition.any().setValue(TextureProperties.ACTIVE, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(TextureProperties.ACTIVE);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
