package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.outpost.OutpostShell.Shell;
import io.github.pkeppeler.deepcharter.wreck.SalvageHeaps;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

/**
 * What a Sleeper's visit breaks (ADR 0072, 0079, 0135): a few blocks of the outpost's zone that the depth does not
 * rate, that a creature can reach, and that are not in {@code deepcharter:never_settled} ({@link OutpostShell} finds
 * them). A storage block spills what it holds, and its own item, into a salvage heap ({@link SalvageHeaps}); any other
 * block is removed and drops nothing, so a visit never litters the hall with items. What was fixed to it (a torch, a
 * sign, a door or a carpet on it, a painting on its side), and what was fixed to that, is gone with it in the same way:
 * it drops nothing and goes to no heap, and each such block is counted as lost. A door is one block of two cells
 * ({@link #cellsOf}).
 */
public final class VisitBreaks {
    /**
     * The most blocks fixed to one eaten block that go with it: far past what a hall holds, so a break is never an
     * unbounded walk. What is left past it falls as vanilla has it fall.
     */
    private static final int MAX_FIXED = 64;

    /** What a run of visits broke: what was lost by block, the heaps made, and the box round every cell changed. */
    public record Broken(Map<Identifier, Integer> lost, int heaps, Optional<BoundingBox> changed) {}

    /** What one break did: the heaps it made, and each cell it emptied or spilled, with the state that stood there. */
    record Break(int heaps, Map<BlockPos, BlockState> gone) {}

    private VisitBreaks() {}

    /**
     * Meets {@code visits} Sleeper's visits: each breaks up to {@code maxBlocks} of the shell's candidates, picked at
     * random. A storage block spills into a heap; any other becomes air and the shell learns of it ({@link
     * Shell#opened}), so what the break lays bare is a candidate for the next pick. A cell a visit broke is not picked
     * again. Returns what was lost and where.
     */
    public static Broken apply(ServerLevel level, Shell shell, int visits, int maxBlocks, RandomSource random) {
        Map<Identifier, Integer> lost = new LinkedHashMap<>();
        int heaps = 0;
        BoundingBox changed = null;
        for (int visit = 0; visit < visits; visit++) {
            for (int broken = 0; broken < maxBlocks; broken++) {
                List<BlockPos> candidates = shell.candidates();
                if (candidates.isEmpty()) {
                    break;
                }
                BlockPos pos = candidates.get(random.nextInt(candidates.size()));
                Break done = breakOne(level, pos, lost);
                heaps += done.heaps();
                done.gone().keySet().forEach(shell::opened);
                BoundingBox cell = BoundingBox.encapsulatingPositions(
                                done.gone().keySet())
                        .orElseThrow()
                        .inflatedBy(1);
                changed = changed == null
                        ? cell
                        : BoundingBox.encapsulatingBoxes(List.of(changed, cell)).orElseThrow();
            }
        }
        return new Broken(lost, heaps, Optional.ofNullable(changed));
    }

    /** The cells of the block at {@code pos}: its own, and the other half's for a door or any block of two halves. */
    static List<BlockPos> cellsOf(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            return List.of(pos);
        }
        DoubleBlockHalf half = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF);
        BlockPos other = pos.relative(half.getDirectionToOther());
        BlockState there = level.getBlockState(other);
        boolean whole = there.is(state.getBlock())
                && there.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == half.getOtherHalf();
        return whole ? List.of(pos, other) : List.of(pos);
    }

    /**
     * Breaks the block at {@code pos} as a creature does: a storage block spills what it holds, and its own item, into
     * a heap; any other block becomes air in all its cells ({@link #cellsOf}) with everything that cannot stay without
     * it, drops nothing, and each of those blocks is counted once in {@code lost}.
     */
    static Break breakOne(ServerLevel level, BlockPos pos, Map<Identifier, Integer> lost) {
        BlockState state = level.getBlockState(pos);
        if (level.getBlockEntity(pos) instanceof Container) {
            // A heap is a whole block, so what was fixed to the storage block stays on it.
            return new Break(
                    SalvageHeaps.spill(level, pos, List.of(new ItemStack(state.getBlock()))), Map.of(pos, state));
        }
        Map<BlockPos, BlockState> gone = new LinkedHashMap<>();
        Deque<BlockPos> next = new ArrayDeque<>();
        remove(level, pos, lost, gone, next);
        for (int fixed = 0; fixed < MAX_FIXED && !next.isEmpty(); ) {
            BlockPos at = next.remove();
            // Gone already as the other half of a door that was queued twice.
            if (!gone.containsKey(at)) {
                remove(level, at, lost, gone, next);
                fixed++;
            }
        }
        // Only now do the neighbours hear of it, as vanilla tells them: sooner, and what was fixed would drop itself.
        gone.forEach((cell, was) -> {
            // So a button or a lever lets go of what it powers.
            was.affectNeighborsAfterRemoval(level, cell, false);
            level.updateNeighborsAt(cell, was.getBlock());
            if (was.hasAnalogOutputSignal()) {
                level.updateNeighbourForOutputSignal(cell, was.getBlock());
            }
            level.getBlockState(cell).updateNeighbourShapes(level, cell, Block.UPDATE_CLIENTS);
        });
        takePaintings(level, gone.keySet());
        return new Break(0, gone);
    }

    /**
     * Silently empties the cells of the block at {@code pos} into {@code gone}, counts it in {@code lost}, and adds to
     * {@code next} each neighbour that could stay while the block stood and cannot now.
     */
    private static void remove(
            ServerLevel level,
            BlockPos pos,
            Map<Identifier, Integer> lost,
            Map<BlockPos, BlockState> gone,
            Deque<BlockPos> next) {
        List<BlockPos> cells = cellsOf(level, pos);
        lost.merge(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()), 1, Integer::sum);
        Set<BlockPos> stood = new LinkedHashSet<>();
        for (BlockPos cell : cells) {
            for (Direction face : Direction.values()) {
                BlockPos beside = cell.relative(face);
                BlockState there = level.getBlockState(beside);
                if (!cells.contains(beside) && !there.isAir() && there.canSurvive(level, beside)) {
                    stood.add(beside);
                }
            }
        }
        for (BlockPos cell : cells) {
            BlockState was = level.getBlockState(cell);
            gone.put(cell, was);
            // A waterlogged block leaves its water.
            level.setBlock(
                    cell,
                    was.getFluidState().createLegacyBlock(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
        }
        for (BlockPos beside : stood) {
            if (!level.getBlockState(beside).canSurvive(level, beside)) {
                next.add(beside);
            }
        }
    }

    /** Takes down, with no item, each painting that lost its wall with {@code cells}; left, it would drop itself. */
    private static void takePaintings(ServerLevel level, Set<BlockPos> cells) {
        AABB round =
                AABB.of(BoundingBox.encapsulatingPositions(cells).orElseThrow()).inflate(0.5);
        // entity-query: a hall with a player's painting in it is loaded round its visitor; one not yet ticking is left
        for (Painting painting : level.getEntitiesOfClass(Painting.class, round)) {
            if (!painting.survives()) {
                painting.discard();
            }
        }
    }
}
