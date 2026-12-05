package io.github.pkeppeler.deepcharter.colony.plinth;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The first colony's vault door (#1878): a strongroom safe standing in a sealed room in layer 2. Used, it opens for the
 * charter whose layer 2 find set made it ({@link FirstColonyVault#open}). Company-grade unbreakable, with no item and
 * no loot. {@link #OPEN} draws its door swung open once it is empty.
 */
public final class VaultBlock extends Block {
    public static final BooleanProperty OPEN = BooleanProperty.create("open");

    VaultBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(OPEN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(OPEN);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer server && level instanceof ServerLevel serverLevel) {
            FirstColonyVault.open(server, serverLevel, pos);
        }
        return InteractionResult.SUCCESS;
    }
}
