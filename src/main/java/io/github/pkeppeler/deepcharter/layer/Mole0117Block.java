package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.handbook.OpenNotePayload;
import io.github.pkeppeler.deepcharter.pod.DrillProof;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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
import net.minecraft.world.phys.Vec3;

/**
 * A cell of MOLE-0117 (#2760, ADR 0326), made as Convoy Nine's pods are ({@link DrownedPodBlock}): two cells by two and
 * three high, one of which draws all of it. It is blocks and no pod, so nobody tows, restores, scraps or breaks it, and
 * nothing that looks for wrecks finds it but the wreck locator, by its name. Its log, Note N18, is in it: using any
 * cell opens and files that.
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

    /**
     * The light of the lamp that Hal left burning on the masthead: it shows the hull and the empty cab. Under the 10
     * that keeps creatures off, for the wreck is no safe place.
     */
    static final int LIGHT = 9;

    /** The middle of that lamp's glass from the drawing cell's middle, of one that faces north (convoy_models.py). */
    private static final Vec3 LAMP = new Vec3(0.5, 1.3125, 0.8125);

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

    /**
     * Where the lamp of the Mole burns that {@code state} at {@code pos} draws; empty for a cell that draws nothing.
     */
    public static Optional<Vec3> lamp(BlockPos pos, BlockState state) {
        if (!state.is(LayerBlocks.MOLE_0117) || state.getValue(PART) != DrownedPodBlock.Part.HULL) {
            return Optional.empty();
        }
        double turn = Math.toRadians(180 - state.getValue(FACING).toYRot());
        return Optional.of(Vec3.atCenterOf(pos).add(LAMP.yRot((float) turn)));
    }

    static int light(BlockState state) {
        return state.getValue(PART) == DrownedPodBlock.Part.HULL ? LIGHT : 0;
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    public boolean drillProof(BlockGetter level, BlockPos pos) {
        return true;
    }

    /** A tow cable takes no hold: the locator names it among the wrecks, so somebody comes for it with one. */
    @Override
    protected InteractionResult useItemOn(
            ItemStack held,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit) {
        if (!held.is(PodRegistry.TOW_CABLE)) {
            return super.useItemOn(held, state, level, pos, player, hand, hit);
        }
        if (player instanceof ServerPlayer person) {
            person.sendOverlayMessage(Component.translatable("message.deepcharter.mole_0117.tow"));
        }
        return InteractionResult.SUCCESS;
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
