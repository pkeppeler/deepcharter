package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.LiningStrainTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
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
 *   <li>{@link #CRACK}: 0 sound, 1 a hairline, 2 open, which only a brick that a pod works on is: left alone it falls
 *       back to the hairline. A brick laid over it is a sound one.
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

    /** Widens the crack of the slag brick at {@code pos} to {@code crack}; a wider one stays. */
    public static void widen(ServerLevel level, BlockPos pos, int crack) {
        BlockState brick = level.getBlockState(pos);
        if (brick.getValue(CRACK) < crack) {
            level.setBlock(pos, brick.setValue(CRACK, crack), Block.UPDATE_CLIENTS);
        }
        if (crack == OPEN) {
            level.scheduleTick(pos, brick.getBlock(), LiningStrainTuning.DEFAULT.closeTicks());
        }
    }

    /** The open crack at {@code pos}, if it is one, falls back to the hairline. */
    public static void close(ServerLevel level, BlockPos pos) {
        BlockState brick = level.getBlockState(pos);
        if (brick.getBlock() instanceof SlagBrickBlock && brick.getValue(CRACK) == OPEN) {
            level.setBlock(pos, brick.setValue(CRACK, HAIRLINE), Block.UPDATE_CLIENTS);
        }
    }

    /** Closes a crack whose pod went with nobody to say so: a pod that was unloaded or taken out of the world. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (LiningStrain.isAtWork(level, pos)) {
            level.scheduleTick(pos, this, LiningStrainTuning.DEFAULT.closeTicks());
        } else {
            close(level, pos);
        }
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
