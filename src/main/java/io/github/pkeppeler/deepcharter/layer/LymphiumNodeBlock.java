package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.pod.DrillProof;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.wreck.ConvoyWreck;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * The Lymphium node on the Basin's floor (#2550): the one place in a world that gives {@link LayerItems#LYMPHIUM},
 * which restores a Hauler. Nothing breaks it and it never runs dry: it gives one to anyone who carries none, until
 * their charter has had its Hauler. So a vial lost on the way is fetched again, and the crew that comes second finds
 * what the first did. Lymphium sells for nothing, so there is no gain in taking more.
 */
public final class LymphiumNodeBlock extends Block implements SimpleWaterloggedBlock, DrillProof {
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 14, 14);

    LymphiumNodeBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(WATERLOGGED, false));
    }

    /** The node as it stands in the Basin's still water. */
    public static BlockState underWater() {
        return LayerBlocks.LYMPHIUM_NODE.defaultBlockState().setValue(WATERLOGGED, true);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WATERLOGGED);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    /** A bucket takes nothing: the flood does not close a dry hole here again. */
    @Override
    public ItemStack pickupBlock(@Nullable LivingEntity user, LevelAccessor level, BlockPos pos, BlockState state) {
        return ItemStack.EMPTY;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public boolean drillProof(BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) {
            take(serverPlayer);
        }
        return InteractionResult.SUCCESS;
    }

    private static void take(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        String line;
        if (inventory.contains(stack -> stack.is(LayerItems.LYMPHIUM))) {
            line = "carried";
        } else if (ConvoyWreck.hasHadItsHauler(player)) {
            line = "closed";
        } else if (inventory.getFreeSlot() < 0) {
            line = "pack_full";
        } else {
            inventory.add(new ItemStack(LayerItems.LYMPHIUM));
            line = "taken";
        }
        // action-bar: message.deepcharter.lymphium.*
        player.sendOverlayMessage(Component.translatable("message.deepcharter.lymphium." + line));
        SoundPackets.playTo(player, line.equals("taken") ? DeepSound.UI_CONFIRM : DeepSound.UI_ERROR);
    }
}
