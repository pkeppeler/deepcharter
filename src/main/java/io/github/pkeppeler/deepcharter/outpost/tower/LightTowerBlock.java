package io.github.pkeppeler.deepcharter.outpost.tower;

import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * The light tower (#1614): two blocks high, like a terminal, a concrete footing and fuel housing below and the lamp
 * above. Fed pod fuel (a used coal, charcoal or biofuel goes in its tank), it burns and lights
 * {@link LightTowerTuning#radius} blocks round its lamp, and Moloch's things keep out of that light; dry, it goes dark.
 * Used with an empty hand it says how long its fuel lasts. The block entity is the lower half's
 * ({@link LightTowerBlockEntity}).
 */
public final class LightTowerBlock extends BaseEntityBlock {
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;

    /** The footing and the fuel housing on it. */
    private static final VoxelShape LOWER = Shapes.or(Block.box(1, 0, 1, 15, 4, 15), Block.box(4, 4, 4, 12, 16, 12));
    /** The mast and the lamp's cage. */
    private static final VoxelShape UPPER = Shapes.or(Block.box(6, 0, 6, 10, 8, 10), Block.box(3, 8, 3, 13, 16, 13));

    LightTowerBlock(Properties properties) {
        super(properties);
        registerDefaultState(
                stateDefinition.any().setValue(HALF, DoubleBlockHalf.LOWER).setValue(BlockStateProperties.LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HALF, BlockStateProperties.LIT);
    }

    /** Only where the lamp has room above the footing. */
    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        Level level = context.getLevel();
        if (pos.getY() >= level.getMaxY() || !level.getBlockState(pos.above()).canBeReplaced(context)) {
            return null;
        }
        return defaultBlockState();
    }

    @Override
    public void setPlacedBy(
            Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        level.setBlock(pos.above(), state.setValue(HALF, DoubleBlockHalf.UPPER), Block.UPDATE_ALL);
    }

    /**
     * The tower item's tooltip lines (its reach, its burn and its tank, and the creature rule), or none for any other
     * stack. A tooltip provider is not handed the stack, so the client adds these from the tooltip event.
     */
    public static List<Component> tooltip(ItemStack stack) {
        if (!stack.is(LightTowerRegistry.LIGHT_TOWER_ITEM)) {
            return List.of();
        }
        LightTowerTuning tuning = LightTowerTuning.DEFAULT;
        return List.of(
                Component.translatable("item.deepcharter.light_tower.tooltip.1", tuning.radius())
                        .withStyle(ChatFormatting.GRAY),
                Component.translatable(
                                "item.deepcharter.light_tower.tooltip.2",
                                tuning.minutesOf(1f),
                                Math.round(tuning.tankLitres()),
                                tuning.minutesOf(tuning.tankLitres()))
                        .withStyle(ChatFormatting.GRAY),
                Component.translatable("item.deepcharter.light_tower.tooltip.3").withStyle(ChatFormatting.GRAY));
    }

    /** {@code pos}, or the block under it when it is the lamp of a tower: where the block entity is. */
    private static BlockPos lowerHalf(BlockGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof LightTowerBlock && state.getValue(HALF) == DoubleBlockHalf.UPPER
                ? pos.below()
                : pos;
    }

    /** A half whose other half is gone goes too, as a door does; the lower half's loss drops the tower. */
    @Override
    protected BlockState updateShape(
            BlockState state,
            LevelReader level,
            ScheduledTickAccess ticks,
            BlockPos pos,
            Direction direction,
            BlockPos neighborPos,
            BlockState neighborState,
            RandomSource random) {
        DoubleBlockHalf half = state.getValue(HALF);
        boolean towardOtherHalf = direction.getAxis() == Direction.Axis.Y
                && (half == DoubleBlockHalf.LOWER) == (direction == Direction.UP);
        if (towardOtherHalf && !(neighborState.is(this) && neighborState.getValue(HALF) != half)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, level, ticks, pos, direction, neighborPos, neighborState, random);
    }

    /**
     * Breaking the lamp in creative takes the footing without a drop; the footing's loss takes the lamp by
     * {@link #updateShape}.
     */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && player.preventsBlockDrops() && state.getValue(HALF) == DoubleBlockHalf.UPPER) {
            BlockPos lower = pos.below();
            BlockState below = level.getBlockState(lower);
            if (below.is(this) && below.getValue(HALF) == DoubleBlockHalf.LOWER) {
                level.setBlock(lower, Blocks.AIR.defaultBlockState(), Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_ALL);
                level.levelEvent(player, LevelEvent.PARTICLES_DESTROY_BLOCK, lower, Block.getId(below));
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? LOWER : UPPER;
    }

    @Override
    protected boolean useShapeForLightOcclusion(BlockState state) {
        return true;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? new LightTowerBlockEntity(pos, state) : null;
    }

    /**
     * {@link BaseEntityBlock} makes its blocks invisible, because most block entities draw themselves. This one is a
     * model.
     */
    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide() || state.getValue(HALF) != DoubleBlockHalf.LOWER
                ? null
                : createTickerHelper(
                        type, LightTowerRegistry.LIGHT_TOWER_ENTITY, (tickLevel, pos, tickState, tower) -> {
                            if (tickLevel instanceof ServerLevel server) {
                                tower.tick(server);
                            }
                        });
    }

    /** Pod fuel goes in the tank; anything else uses the tower as an empty hand does. */
    @Override
    protected InteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit) {
        if (!stack.is(PodFuelItems.TAG)) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        if (player instanceof ServerPlayer server
                && level.getBlockEntity(lowerHalf(level, pos)) instanceof LightTowerBlockEntity tower) {
            tower.feed(server, stack);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer server
                && level.getBlockEntity(lowerHalf(level, pos)) instanceof LightTowerBlockEntity tower) {
            tower.report(server);
        }
        return InteractionResult.SUCCESS;
    }
}
