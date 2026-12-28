package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Slag brick as it stands in a lining (#715). Neither state changes what it holds back: a cracked brick is a whole
 * block, and only a crewed pod beside it makes it worse ({@code LiningStrain}).
 *
 * <ul>
 *   <li>{@link #CRACK}: 0 sound, 1 a hairline, 2 open. A brick laid over it is a sound one.
 *   <li>{@link #FUSED}: a pod with the better liner laid it, so it strains more slowly.
 * </ul>
 */
public final class SlagBrickBlock extends Block {
    public static final int HAIRLINE = 1;
    public static final int OPEN = 2;

    public static final IntegerProperty CRACK = IntegerProperty.create("crack", 0, OPEN);
    public static final BooleanProperty FUSED = BooleanProperty.create("fused");

    public SlagBrickBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(CRACK, 0).setValue(FUSED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(CRACK, FUSED);
    }

    public static boolean isCracked(BlockState state) {
        return state.getBlock() instanceof SlagBrickBlock && state.getValue(CRACK) > 0;
    }

    /** A person on foot re-lines a cracked brick with one from the hand. */
    @Override
    protected InteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit) {
        if (!isCracked(state) || !stack.is(asItem()) || !player.mayBuild()) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        if (!level.isClientSide()) {
            level.setBlock(pos, defaultBlockState(), Block.UPDATE_CLIENTS);
            level.playSound(null, pos, DeepSound.POD_LINING_PLACE.event(), SoundSource.BLOCKS);
            stack.consume(1, player);
        }
        return InteractionResult.SUCCESS;
    }
}
