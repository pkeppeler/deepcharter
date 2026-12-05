package io.github.pkeppeler.deepcharter.colony.plinth;

import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.pod.DrillProof;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * The plinth (#1878): the colony block where a charter places one find set's finds for good; the set's trophy grows on
 * it as they arrive. It places only on the colony's pad ({@link FindSets#placeRefusal}). Used with a find, it takes the
 * find for good ({@link FindSets#place}); used with an empty hand, it says how far its set has come, and a completed
 * set's plinth hands out what its set pays that a plinth can hand ({@link FindSets#use}). A plinth with a find on it
 * cannot be broken, by hand or by a pod's drill ({@link FindSets#mayBreak}); an empty one comes away as an item.
 *
 * <p>The block draws only the stone base and its plaque; the build on top is the block entity's renderer's.
 */
public final class PlinthBlock extends BaseEntityBlock implements DrillProof {
    /** The stone base, a full block, so the build stands on top of it. */
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 16, 16);
    /** How often a plinth checks its finds against the saved record, in ticks. */
    private static final int RECONCILE_TICKS = 40;

    PlinthBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HorizontalDirectionalBlock.FACING);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        if (context.getPlayer() instanceof ServerPlayer player) {
            Optional<Component> refusal = FindSets.placeRefusal(player, context.getClickedPos());
            if (refusal.isPresent()) {
                // action-bar: deepcharter.find_set.refusal.no_charter deepcharter.find_set.refusal.colony_only
                player.sendOverlayMessage(refusal.get());
                return null;
            }
        }
        return defaultBlockState()
                .setValue(
                        HorizontalDirectionalBlock.FACING,
                        context.getHorizontalDirection().getOpposite());
    }

    @Override
    public void setPlacedBy(
            Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof PlinthBlockEntity plinth) {
            FindSets.claim(player, plinth);
        }
    }

    /** A pod's drill leaves a plinth with a find on it, as a hand must. */
    @Override
    public boolean drillProof(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof PlinthBlockEntity plinth && !FindSets.mayBreak(plinth);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PlinthBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide()
                ? null
                : createTickerHelper(type, PlinthRegistry.PLINTH_ENTITY, (tickLevel, pos, tickState, plinth) -> {
                    if (tickLevel instanceof ServerLevel server
                            && Math.floorMod(server.getGameTime() + pos.asLong(), RECONCILE_TICKS) == 0) {
                        FindSets.reconcile(server, plinth);
                    }
                });
    }

    @Override
    protected InteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit) {
        if (FindRegistry.findOf(stack).isEmpty()) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        if (player instanceof ServerPlayer server && level.getBlockEntity(pos) instanceof PlinthBlockEntity plinth) {
            FindSets.place(server, plinth, stack);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer server && level.getBlockEntity(pos) instanceof PlinthBlockEntity plinth) {
            FindSets.use(server, plinth);
        }
        return InteractionResult.SUCCESS;
    }
}
