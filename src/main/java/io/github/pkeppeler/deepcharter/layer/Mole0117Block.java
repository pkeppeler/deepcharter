package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.handbook.OpenNotePayload;
import io.github.pkeppeler.deepcharter.pod.DrillProof;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A cell of MOLE-0117 (#2760, ADR 0326), made as Convoy Nine's pods are ({@link DrownedPodBlock}): two cells by two and
 * three high, one of which draws all of it. It is blocks and no pod, so nobody tows, restores, scraps or breaks it, and
 * nothing that looks for wrecks finds it. Its log, Note N18, is in it: using any cell opens and files that.
 */
public final class Mole0117Block extends HorizontalDirectionalBlock implements UnscoopableWater, DrillProof {
    /** Hal's Mole log. */
    public static final int LOG = 18;

    public static final EnumProperty<DrownedPodBlock.Part> PART = DrownedPodBlock.PART;
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    /** Cells across, both ways. */
    public static final int SIDE = 2;

    /** Cells high. */
    public static final int HEIGHT = 3;

    Mole0117Block(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition
                .any()
                .setValue(FACING, Direction.NORTH)
                .setValue(PART, DrownedPodBlock.Part.SHELL)
                .setValue(WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, WATERLOGGED);
    }

    /**
     * The cells of one that faces {@code facing}, by their places, {@code corner} being its lowest to the north-west.
     * The cell that draws it is the one its model turns about, so it is another corner for each way.
     */
    public static Map<BlockPos, BlockState> cells(BlockPos corner, Direction facing, boolean inWater) {
        BlockPos drawn = corner.offset(
                facing == Direction.EAST || facing == Direction.SOUTH ? 1 : 0,
                1,
                facing == Direction.SOUTH || facing == Direction.WEST ? 1 : 0);
        Map<BlockPos, BlockState> cells = new HashMap<>();
        for (BlockPos at : BlockPos.betweenClosed(corner, corner.offset(SIDE - 1, HEIGHT - 1, SIDE - 1))) {
            cells.put(
                    at.immutable(),
                    LayerBlocks.MOLE_0117
                            .defaultBlockState()
                            .setValue(FACING, facing)
                            .setValue(PART, at.equals(drawn) ? DrownedPodBlock.Part.HULL : DrownedPodBlock.Part.SHELL)
                            .setValue(WATERLOGGED, inWater));
        }
        return cells;
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    public boolean drillProof(BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer reader) {
            NoteBlock.use(reader, Notes.id(LOG), payload -> OpenNotePayload.send(reader, payload));
        }
        return InteractionResult.SUCCESS;
    }
}
