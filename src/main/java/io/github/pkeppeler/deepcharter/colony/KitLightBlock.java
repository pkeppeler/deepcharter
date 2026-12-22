package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A kit block that runs on the town's power: a lamp or a glowing panel. Lit ({@link TextureProperties#ACTIVE}) it gives
 * its light and its model glows; out, it gives none. It is placed lit; {@link TownLights} puts the colony's out while
 * the town has no power.
 */
final class KitLightBlock extends KitFacingBlock {
    KitLightBlock(Properties properties, int light, VoxelShape north) {
        super(properties.lightLevel(state -> state.getValue(TextureProperties.ACTIVE) ? light : 0), north);
        registerDefaultState(defaultBlockState().setValue(TextureProperties.ACTIVE, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(TextureProperties.ACTIVE);
    }
}
