package io.github.pkeppeler.deepcharter.handbook.placed;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.Mole0117Block;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Whether a Note may lie at a place, by its blocks alone (#2760). It reads only chunks that are there; the caller has
 * asked {@link #canRead} for them.
 */
final class NoteGround {
    /** What the world itself puts in the layers. Whatever else is there was set by somebody, or is a structure's. */
    private static final TagKey<Block> UNTOUCHED =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "note_ground"));

    /** Open rows over a Note. */
    private static final int OPEN_ROWS = 3;
    /** Blocks round a Note with no lava and no running water. */
    private static final int CALM = 2;
    /** Open cells round the Mole, past the ones it stands in: a body goes round it on every side. */
    private static final int ROUND = 2;

    private final PlacedNotesTuning tuning = PlacedNotesTuning.DEFAULT;
    private final ServerLevel level;
    private final LoadedBlocks blocks;

    NoteGround(ServerLevel level) {
        this.level = level;
        this.blocks = new LoadedBlocks(level);
    }

    /** Whether every chunk within {@code reach} blocks of the column of {@code at} is there to read. */
    boolean canRead(BlockPos at, int reach) {
        return ChunkPos.rangeClosed(
                        ChunkPos.containing(at.offset(-reach, 0, -reach)),
                        ChunkPos.containing(at.offset(reach, 0, reach)))
                .allMatch(chunk -> LoadedBlocks.isLoaded(level, chunk.x(), chunk.z()));
    }

    private static boolean isEmpty(BlockState state) {
        return state.isAir() || state.getBlock() instanceof LiquidBlock;
    }

    /** Air, or water that stands still. */
    boolean isOpen(BlockPos at) {
        BlockState state = blocks.getBlockState(at);
        FluidState fluid = state.getFluidState();
        return (fluid.isEmpty() || (fluid.is(FluidTags.WATER) && fluid.isSource()))
                && state.getCollisionShape(blocks, at).isEmpty();
    }

    /** Whether {@code at} and what a body needs over it are open. */
    private boolean isOpenUp(BlockPos at) {
        for (int up = 0; up < OPEN_ROWS; up++) {
            if (!isOpen(at.above(up))) {
                return false;
            }
        }
        return true;
    }

    /** Whether who is within {@code round} blocks across the ground of {@code low} to {@code high} has been loaded. */
    boolean hasEntities(BlockPos low, BlockPos high, int round) {
        return ChunkPos.rangeClosed(
                        ChunkPos.containing(low.offset(-round, 0, -round)),
                        ChunkPos.containing(high.offset(round, 0, round)))
                .allMatch(chunk -> level.areEntitiesLoaded(chunk.pack()));
    }

    /**
     * Whether no pod and no creature is within {@code round} of the blocks from {@code low} to {@code high}. False too
     * while what is there has not been loaded.
     */
    boolean isVacant(BlockPos low, BlockPos high, int round) {
        // entity-query: only once the entities of all the chunks it asks are loaded
        return hasEntities(low, high, round)
                && level.getEntities(
                                (Entity) null,
                                AABB.encapsulatingFullBlocks(low, high).inflate(round),
                                one -> one instanceof PodEntity || one instanceof LivingEntity)
                        .isEmpty();
    }

    /** Whether nothing but the world's own is within {@code reach} of {@code at}, and no lava or stream close by. */
    boolean isUntouched(BlockPos at, int reach) {
        for (BlockPos near : BlockPos.betweenClosed(at.offset(-reach, -CALM, -reach), at.offset(reach, 4, reach))) {
            BlockState state = blocks.getBlockState(near);
            if (!isEmpty(state) && !state.is(UNTOUCHED)) {
                return false;
            }
            FluidState fluid = state.getFluidState();
            if (!fluid.isEmpty()
                    && near.closerToCenterThan(Vec3.atCenterOf(at), CALM + 0.9)
                    && (fluid.is(FluidTags.LAVA) || !fluid.isSource())) {
                return false;
            }
        }
        return true;
    }

    /** Whether a Note may lie at {@code at}: on level ground, open over it. */
    boolean holdsSheet(BlockPos at) {
        // What stands in the cell already, a glowcap, stays.
        BlockPos under = at.below();
        return blocks.getBlockState(under).isFaceSturdy(blocks, under, Direction.UP)
                && isEmpty(blocks.getBlockState(at))
                && isOpenUp(at);
    }

    /** Where beside {@code at} a lamp may stand; the farthest from {@code from}, so that it hides nothing. */
    Optional<BlockPos> lampBeside(BlockPos at, BlockPos from) {
        return Direction.Plane.HORIZONTAL.stream()
                .map(at::relative)
                .filter(this::holdsSheet)
                .max((one, other) -> Double.compare(one.distSqr(from), other.distSqr(from)));
    }

    /**
     * Whether MOLE-0117 may stand with its lowest north-western cell at {@code corner}: all four of its columns on one
     * level of rock that goes down whole, so that it lies over no shaft and no drift, and with a way round it.
     */
    boolean holdsMole(BlockPos corner) {
        BlockPos far = corner.offset(Mole0117Block.SIDE - 1, 0, Mole0117Block.SIDE - 1);
        for (BlockPos at : BlockPos.betweenClosed(corner, far)) {
            if (!holdsSheet(at)) {
                return false;
            }
        }
        for (BlockPos at : BlockPos.betweenClosed(corner.offset(-1, -tuning.moleSolid(), -1), far.offset(1, -1, 1))) {
            if (!blocks.getBlockState(at).isCollisionShapeFullBlock(blocks, at)) {
                return false;
            }
        }
        // The ground round it may rise or fall by a row.
        for (BlockPos at : BlockPos.betweenClosed(
                corner.offset(-ROUND, 1, -ROUND), far.offset(ROUND, Mole0117Block.HEIGHT, ROUND))) {
            if (!isOpen(at)) {
                return false;
            }
        }
        return true;
    }

    /** Whether {@code to} may be made out from {@code eye}: only what nobody sees through hides it. */
    boolean isInView(Vec3 eye, Vec3 to) {
        return isReached(eye, to, cell -> blocks.getBlockState(cell).canOcclude());
    }

    /** Whether {@code to} is in plain view from {@code eye}, with no crystal, growth or anything else between. */
    boolean isClear(Vec3 eye, Vec3 to) {
        BlockPos end = BlockPos.containing(to);
        return isReached(eye, to, cell -> !cell.equals(end) && !isOpen(cell));
    }

    private static boolean isReached(Vec3 eye, Vec3 to, Predicate<BlockPos> hides) {
        return BlockGetter.traverseBlocks(
                eye, to, hides, (hiding, cell) -> hiding.test(cell) ? Boolean.FALSE : null, hiding -> Boolean.TRUE);
    }

    BlockState state(BlockPos at) {
        return blocks.getBlockState(at);
    }
}
