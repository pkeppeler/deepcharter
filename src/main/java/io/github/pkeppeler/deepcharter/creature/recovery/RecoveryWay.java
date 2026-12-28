package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The way a Recovery unit goes (#930): cell by cell, never through a fluid, a light tower's light or a block with a
 * collision shape. A block without one, such as a sign, a rail or a plant, does not stop it. The search runs out
 * from the hull, each cell once and to a bound, so a pod that is shut in has no way to it. Reads loaded ground
 * only.
 */
final class RecoveryWay {
    private static final long NONE = Long.MIN_VALUE;
    private static final Direction[] SIDES = Direction.values();

    private RecoveryWay() {}

    /**
     * The way from a cell where one may start to {@code pod}, that cell first: the nearest that {@code start} allows of
     * those {@link RecoveryTuning.Way#minSteps} off or more. A pod in a pocket with less room than that has none: a
     * unit never appears in a space that is shut.
     */
    static Optional<List<BlockPos>> from(ServerLevel level, PodEntity pod, Predicate<BlockPos> start) {
        return search(level, pod, RecoveryTuning.DEFAULT.way().minSteps(), start);
    }

    /** The way from {@code cell} to {@code pod}, {@code cell} first; empty where none is open. */
    static Optional<List<BlockPos>> between(ServerLevel level, PodEntity pod, BlockPos cell) {
        return search(level, pod, 0, cell::equals);
    }

    private static Optional<List<BlockPos>> search(
            ServerLevel level, PodEntity pod, int least, Predicate<BlockPos> goal) {
        RecoveryTuning.Way tuning = RecoveryTuning.DEFAULT.way();
        LoadedBlocks blocks = new LoadedBlocks(level);
        Long2LongOpenHashMap from = new Long2LongOpenHashMap();
        LongOpenHashSet asked = new LongOpenHashSet();
        LongArrayFIFOQueue next = new LongArrayFIFOQueue();
        List<BlockPos> hull = hull(pod);
        hull.forEach(cell -> asked.add(cell.asLong()));
        for (BlockPos cell : hull) {
            for (Direction side : SIDES) {
                BlockPos beside = cell.relative(side);
                if (asked.add(beside.asLong()) && isOpen(level, blocks, beside)) {
                    from.put(beside.asLong(), NONE);
                    next.enqueue(beside.asLong());
                }
            }
        }
        int steps = 1;
        // Breadth first, a ring at a time: every cell of a ring is as many steps from the hull.
        while (!next.isEmpty() && steps <= tuning.maxSteps()) {
            for (int left = next.size(); left > 0; left--) {
                long at = next.dequeueLong();
                BlockPos cell = BlockPos.of(at);
                if (steps >= least && goal.test(cell)) {
                    return Optional.of(back(from, at));
                }
                if (from.size() >= tuning.mostCells()) {
                    continue;
                }
                for (Direction side : SIDES) {
                    BlockPos to = cell.relative(side);
                    if (asked.add(to.asLong()) && isOpen(level, blocks, to)) {
                        from.put(to.asLong(), at);
                        next.enqueue(to.asLong());
                    }
                }
            }
            steps++;
        }
        return Optional.empty();
    }

    /** The cells that {@code pod}'s box fills: no way leads through the hull. */
    private static List<BlockPos> hull(PodEntity pod) {
        AABB box = pod.getBoundingBox().deflate(0.05);
        List<BlockPos> cells = new ArrayList<>();
        BlockPos.betweenClosed(box).forEach(cell -> cells.add(cell.immutable()));
        return cells;
    }

    private static List<BlockPos> back(Long2LongOpenHashMap from, long start) {
        List<BlockPos> way = new ArrayList<>();
        for (long at = start; at != NONE; at = from.get(at)) {
            way.add(BlockPos.of(at));
        }
        return List.copyOf(way);
    }

    static boolean isOpen(ServerLevel level, BlockPos cell) {
        return isOpen(level, new LoadedBlocks(level), cell);
    }

    private static boolean isOpen(ServerLevel level, LoadedBlocks blocks, BlockPos cell) {
        if (!LoadedBlocks.isLoaded(level, cell)) {
            return false;
        }
        BlockState state = blocks.getBlockState(cell);
        return state.getFluidState().isEmpty()
                && state.getCollisionShape(blocks, cell).isEmpty()
                && !DrawSources.inTowerLight(level, Vec3.atCenterOf(cell));
    }
}
