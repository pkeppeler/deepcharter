package io.github.pkeppeler.deepcharter.creature.scab;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Overgrowth;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The way the Scabs come (#931): from open lava or the wall of an artery, over any rock they can hold on to, to the
 * mouth where a fresh bore leaves the open ground or goes on from an old shaft. The search runs out from the mouth,
 * each cell once and to a bound, and the way back along it is the way they go. Reads loaded ground only.
 */
final class ScabWalk {
    /**
     * A mouth and the way to it.
     *
     * @param mouth the row of the bore that is open to a cave or to an old shaft
     * @param way   the cells they go by, the first beside the lava and the last at the mouth
     */
    record Found(FreshBores.Row mouth, List<BlockPos> way) {
        Found {
            way = List.copyOf(way);
        }
    }

    private static final long NONE = Long.MIN_VALUE;

    private ScabWalk() {}

    /**
     * The way to the open mouth among {@code rows} that lies nearest {@code pod}, if lava lies in reach. {@code out}
     * says of a cell whether one may come out there.
     */
    static Optional<Found> find(ServerLevel level, List<FreshBores.Row> rows, Vec3 pod, Predicate<BlockPos> out) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        LongOpenHashSet bored = new LongOpenHashSet();
        rows.forEach(row -> row.cells().forEach(cell -> bored.add(cell.asLong())));
        Optional<FreshBores.Row> mouth = rows.stream()
                .filter(row -> !rim(blocks, row, bored).isEmpty())
                .min(Comparator.comparingDouble(row -> row.cells().getFirst().distToCenterSqr(pod)));
        if (mouth.isEmpty() || lined(blocks, mouth.get())) {
            return Optional.empty();
        }
        return walk(blocks, rim(blocks, mouth.get(), bored), bored, out).map(way -> new Found(mouth.get(), way));
    }

    /** Whether lining lies at the mouth, which they do not cross. */
    static boolean lined(LoadedBlocks blocks, FreshBores.Row mouth) {
        int reach = ScabTuning.DEFAULT.place().holdReach();
        BlockPos low = mouth.cells().getFirst().offset(-reach, -reach, -reach);
        BlockPos high = mouth.cells().getLast().offset(reach, reach, reach);
        for (BlockPos near : BlockPos.betweenClosed(low, high)) {
            if (blocks.getBlockState(near).is(Overgrowth.LINING)) {
                return true;
            }
        }
        return false;
    }

    /** Where one can hold on at the open side of {@code row}: over a shaft's top, or before a tunnel's ends. */
    private static List<BlockPos> rim(LoadedBlocks blocks, FreshBores.Row row, LongOpenHashSet bored) {
        List<BlockPos> rim = new ArrayList<>();
        BlockPos low = row.cells().getFirst();
        BlockPos high = row.cells().getLast();
        if (row.axis() == Direction.Axis.Y) {
            for (BlockPos cell : BlockPos.betweenClosed(low.offset(-1, 1, -1), high.offset(1, 1, 1))) {
                add(blocks, cell, bored, rim);
            }
            return rim;
        }
        for (BlockPos cell : row.cells()) {
            add(blocks, cell.relative(row.axis(), 1), bored, rim);
            add(blocks, cell.relative(row.axis(), -1), bored, rim);
        }
        return rim;
    }

    private static void add(LoadedBlocks blocks, BlockPos cell, LongOpenHashSet bored, List<BlockPos> rim) {
        if (!bored.contains(cell.asLong()) && walkable(blocks, cell)) {
            rim.add(cell.immutable());
        }
    }

    /**
     * Whether one can be in {@code cell}: nothing in it, and rock at a side or an edge of it to hold on to, below,
     * beside or above. They take no hold on lining, nor beside it, so a ring of it in a shaft stops them.
     */
    static boolean walkable(LoadedBlocks blocks, BlockPos cell) {
        if (!free(blocks, cell)) {
            return false;
        }
        boolean holds = false;
        for (BlockPos near : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) {
            if (near.distManhattan(cell) > 2) {
                continue;
            }
            BlockState state = blocks.getBlockState(near);
            if (state.is(Overgrowth.LINING)) {
                return false;
            }
            holds |= state.isCollisionShapeFullBlock(blocks, near);
        }
        return holds;
    }

    private static boolean free(LoadedBlocks blocks, BlockPos cell) {
        BlockState state = blocks.getBlockState(cell);
        // Ground that is not loaded reads as air over air, so nothing there can be stood on.
        return state.getFluidState().isEmpty()
                && state.getCollisionShape(blocks, cell).isEmpty();
    }

    private static Optional<List<BlockPos>> walk(
            LoadedBlocks blocks, List<BlockPos> rim, LongOpenHashSet bored, Predicate<BlockPos> out) {
        ScabTuning.Draw tuning = ScabTuning.DEFAULT.draw();
        Long2LongOpenHashMap from = new Long2LongOpenHashMap();
        // Every cell is asked once, those that will not do as well.
        LongOpenHashSet asked = new LongOpenHashSet(bored);
        LongArrayFIFOQueue next = new LongArrayFIFOQueue();
        for (BlockPos cell : rim) {
            from.put(cell.asLong(), NONE);
            asked.add(cell.asLong());
            next.enqueue(cell.asLong());
        }
        while (!next.isEmpty() && from.size() < tuning.mostCells()) {
            long at = next.dequeueLong();
            BlockPos cell = BlockPos.of(at);
            // Breadth first: the way back is as long as this cell is far.
            List<BlockPos> way = beside(blocks, cell) && out.test(cell) ? back(from, at) : List.of();
            if (way.size() > tuning.pair() && way.size() <= tuning.maxSteps()) {
                return Optional.of(way);
            }
            for (Direction side : Direction.values()) {
                BlockPos to = cell.relative(side);
                if (asked.add(to.asLong()) && walkable(blocks, to)) {
                    from.put(to.asLong(), at);
                    next.enqueue(to.asLong());
                }
            }
        }
        return Optional.empty();
    }

    /** Whether one can come out into {@code cell}: open lava lies at a side of it, or the wall of an artery. */
    private static boolean beside(LoadedBlocks blocks, BlockPos cell) {
        for (Direction side : Direction.values()) {
            BlockState state = blocks.getBlockState(cell.relative(side));
            if (state.getFluidState().is(FluidTags.LAVA) || state.is(LayerBlocks.ARTERY)) {
                return true;
            }
        }
        return false;
    }

    private static List<BlockPos> back(Long2LongOpenHashMap from, long at) {
        List<BlockPos> way = new ArrayList<>();
        for (long cell = at; cell != NONE; cell = from.get(cell)) {
            way.add(BlockPos.of(cell));
        }
        return way;
    }
}
