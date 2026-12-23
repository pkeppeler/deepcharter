package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.outpost.OutpostShell.Shell;
import io.github.pkeppeler.deepcharter.wreck.SalvageHeaps;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * What a Sleeper's visit breaks (ADR 0072, 0079, 0135): a few blocks of the outpost's zone that the depth does not
 * rate, that a creature can reach, and that are not in {@code deepcharter:never_settled} ({@link OutpostShell} finds
 * them). A storage block spills what it holds, and its own item, into a salvage heap ({@link SalvageHeaps}); any other
 * block is removed and drops nothing, so a visit never litters the hall with items. A door is one block of two cells
 * ({@link #cellsOf}).
 */
public final class VisitBreaks {
    /** What a run of visits broke: what was lost by block, the heaps made, and the box round every cell changed. */
    public record Broken(Map<Identifier, Integer> lost, int heaps, Optional<BoundingBox> changed) {}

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
                List<BlockPos> cells = cellsOf(level, pos);
                heaps += breakOne(level, pos, lost);
                cells.forEach(shell::opened);
                BoundingBox cell =
                        BoundingBox.encapsulatingPositions(cells).orElseThrow().inflatedBy(1);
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
     * a heap; any other block becomes air in all its cells ({@link #cellsOf}), drops nothing and is counted once in
     * {@code lost}. Returns how many heaps it made.
     */
    static int breakOne(ServerLevel level, BlockPos pos, Map<Identifier, Integer> lost) {
        BlockState state = level.getBlockState(pos);
        if (level.getBlockEntity(pos) instanceof Container) {
            return SalvageHeaps.spill(level, pos, List.of(new ItemStack(state.getBlock())));
        }
        lost.merge(BuiltInRegistries.BLOCK.getKey(state.getBlock()), 1, Integer::sum);
        BlockState air = Blocks.AIR.defaultBlockState();
        List<BlockPos> others = new ArrayList<>(cellsOf(level, pos));
        others.remove(pos);
        // The other half goes silently first: half a door that hears its other half go drops the door.
        for (BlockPos cell : others) {
            level.setBlock(cell, air, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
        }
        // Removed as vanilla removes it, so a button or a lever lets go of what it powers.
        level.setBlock(pos, air, Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
        for (BlockPos cell : others) {
            level.updateNeighborsAt(cell, state.getBlock());
            air.updateNeighbourShapes(level, cell, Block.UPDATE_CLIENTS);
        }
        return 0;
    }
}
