package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.pod.DrillProof;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/**
 * A cell of a drowned pod of Convoy Nine (#2550): a Prospector on the Drowned Road, its hatch sealed, a lamp lit and
 * its crew at rest behind the glass. The pod is a cube of three cells a side. The middle one draws all of it, and the
 * rest draw nothing and only stop what runs into them. No cell breaks, by hand, drill or
 * charge, and none gives anything: it is a grave.
 */
public final class DrownedPodBlock extends HorizontalDirectionalBlock implements SimpleWaterloggedBlock, DrillProof {
    /** What a cell draws. A block's model reaches one block past it each way, so the middle one draws the whole pod. */
    public enum Part implements StringRepresentable {
        HULL("hull"),
        SHELL("shell");

        private final String id;

        Part(String id) {
            this.id = id;
        }

        @Override
        public String getSerializedName() {
            return id;
        }
    }

    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    /** Cells from the middle one to a side of the pod. */
    public static final int REACH = 1;

    DrownedPodBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition
                .any()
                .setValue(FACING, Direction.NORTH)
                .setValue(PART, Part.SHELL)
                .setValue(WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, WATERLOGGED);
    }

    /**
     * The cell {@code dx}, {@code dy}, {@code dz} from the middle of a pod that faces {@code facing}, each from -{@link
     * #REACH} to {@link #REACH}, under water.
     */
    public static BlockState cell(Direction facing, int dx, int dy, int dz) {
        Part part = dx == 0 && dy == 0 && dz == 0 ? Part.HULL : Part.SHELL;
        return LayerBlocks.DROWNED_POD
                .defaultBlockState()
                .setValue(FACING, facing)
                .setValue(PART, part)
                .setValue(WATERLOGGED, true);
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
    public boolean drillProof(BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.sendOverlayMessage(Component.translatable("message.deepcharter.convoy.sealed"));
        }
        return InteractionResult.SUCCESS;
    }
}
