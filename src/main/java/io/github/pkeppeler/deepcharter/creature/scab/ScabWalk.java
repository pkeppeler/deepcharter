package io.github.pkeppeler.deepcharter.creature.scab;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Overgrowth;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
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
     * The row among {@code rows} nearest {@code pod} that is open to a cave or an old shaft, unless lining holds it.
     */
    static Optional<FreshBores.Row> mouth(ServerLevel level, List<FreshBores.Row> rows, Vec3 pod) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        Ground ground = new Ground(blocks);
        LongOpenHashSet bored = cells(rows);
        return rows.stream()
                .sorted(Comparator.comparingDouble(row -> row.cells().getFirst().distToCenterSqr(pod)))
                .filter(row -> !rim(ground, row, bored).isEmpty())
                .findFirst()
                .filter(row -> !lined(blocks, row));
    }

    /**
     * The way to {@code mouth}, a row of {@code rows}, if lava lies in reach. {@code out} says of a cell whether one
     * may come out there.
     */
    static Optional<Found> find(
            ServerLevel level, List<FreshBores.Row> rows, FreshBores.Row mouth, Predicate<BlockPos> out) {
        Ground ground = new Ground(new LoadedBlocks(level));
        LongOpenHashSet bored = cells(rows);
        return walk(ground, rim(ground, mouth, bored), bored, out).map(way -> new Found(mouth, way));
    }

    private static LongOpenHashSet cells(List<FreshBores.Row> rows) {
        LongOpenHashSet bored = new LongOpenHashSet();
        rows.forEach(row -> row.cells().forEach(cell -> bored.add(cell.asLong())));
        return bored;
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
    private static List<BlockPos> rim(Ground ground, FreshBores.Row row, LongOpenHashSet bored) {
        List<BlockPos> rim = new ArrayList<>();
        BlockPos low = row.cells().getFirst();
        BlockPos high = row.cells().getLast();
        if (row.axis() == Direction.Axis.Y) {
            for (BlockPos cell : BlockPos.betweenClosed(low.offset(-1, 1, -1), high.offset(1, 1, 1))) {
                add(ground, cell, bored, rim);
            }
            return rim;
        }
        for (BlockPos cell : row.cells()) {
            add(ground, cell.relative(row.axis(), 1), bored, rim);
            add(ground, cell.relative(row.axis(), -1), bored, rim);
        }
        return rim;
    }

    private static void add(Ground ground, BlockPos cell, LongOpenHashSet bored, List<BlockPos> rim) {
        if (!bored.contains(cell.asLong()) && ground.walkable(cell)) {
            rim.add(cell.immutable());
        }
    }

    /** Whether one can be in {@code cell} ({@link Ground#walkable}). */
    static boolean walkable(LoadedBlocks blocks, BlockPos cell) {
        return new Ground(blocks).walkable(cell);
    }

    /**
     * The ground as one search reads it: each block once, since every cell asks after eighteen round it.
     *
     * @param kinds    what each block read so far is to a Scab, by its place
     * @param sections whether each section of a chunk asked so far may hold lining
     */
    private record Ground(LoadedBlocks blocks, Long2ByteOpenHashMap kinds, Map<Long, Boolean> sections) {
        private static final byte FREE = 1;
        private static final byte HOLD = 2;
        private static final byte LINING = 4;
        private static final byte SOURCE = 8;

        private Ground(LoadedBlocks blocks) {
            this(blocks, new Long2ByteOpenHashMap(), new HashMap<>());
        }

        private boolean is(BlockPos cell, byte kind) {
            long at = cell.asLong();
            byte known = kinds.getOrDefault(at, (byte) -1);
            if (known < 0) {
                known = read(cell);
                kinds.put(at, known);
            }
            return (known & kind) != 0;
        }

        private byte read(BlockPos cell) {
            BlockState state = blocks.getBlockState(cell);
            FluidState fluid = state.getFluidState();
            boolean free =
                    fluid.isEmpty() && state.getCollisionShape(blocks, cell).isEmpty();
            boolean hold = !free && state.isCollisionShapeFullBlock(blocks, cell);
            boolean source = fluid.is(FluidTags.LAVA) || state.is(LayerBlocks.ARTERY);
            return (byte) ((free ? FREE : 0)
                    | (hold ? HOLD : 0)
                    | (state.is(Overgrowth.LINING) ? LINING : 0)
                    | (source ? SOURCE : 0));
        }

        /**
         * Whether one can be in {@code cell}: nothing in it, and rock at a side or an edge of it to hold on to, below,
         * beside or above. They keep as far off lining as their crust does, so four bricks round a mouth stop them.
         */
        private boolean walkable(BlockPos cell) {
            if (!is(cell, FREE)) {
                return false;
            }
            boolean holds = false;
            if (isLinedNear(cell)) {
                return false;
            }
            for (BlockPos near : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) {
                if (near.distManhattan(cell) > 2) {
                    continue;
                }
                holds |= is(near, HOLD);
            }
            return holds;
        }

        private boolean isLinedNear(BlockPos cell) {
            int reach = ScabTuning.DEFAULT.place().holdReach();
            BlockPos low = cell.offset(-reach, -reach, -reach);
            BlockPos high = cell.offset(reach, reach, reach);
            // Brick is rare: most sections of a chunk say at once that they hold none.
            boolean any = false;
            for (int x = low.getX() >> 4; x <= high.getX() >> 4; x++) {
                for (int y = low.getY() >> 4; y <= high.getY() >> 4; y++) {
                    for (int z = low.getZ() >> 4; z <= high.getZ() >> 4; z++) {
                        any |= sections.computeIfAbsent(SectionPos.asLong(x, y, z), this::holdsLining);
                    }
                }
            }
            if (any) {
                for (BlockPos near : BlockPos.betweenClosed(low, high)) {
                    if (is(near, LINING)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean holdsLining(long at) {
            Level level = blocks.level();
            int x = SectionPos.x(at);
            int z = SectionPos.z(at);
            int y = SectionPos.y(at);
            return LoadedBlocks.isLoaded(level, x, z)
                    && y >= level.getMinSectionY()
                    && y <= level.getMaxSectionY()
                    && level.getChunk(x, z)
                            .getSection(level.getSectionIndexFromSectionY(y))
                            .maybeHas(state -> state.is(Overgrowth.LINING));
        }

        /** Whether one can come out into {@code cell}: open lava lies at a side of it, or the wall of an artery. */
        private boolean beside(BlockPos cell) {
            for (Direction side : Direction.values()) {
                if (is(cell.relative(side), SOURCE)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static Optional<List<BlockPos>> walk(
            Ground ground, List<BlockPos> rim, LongOpenHashSet bored, Predicate<BlockPos> out) {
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
            // Breadth first: the way back is as long as this cell is far. Each of a group stops a cell short of the one
            // before it, so it is longer than the largest group.
            List<BlockPos> way = ground.beside(cell) && out.test(cell) ? back(from, at) : List.of();
            if (way.size() > tuning.alarmPair() && way.size() <= tuning.maxSteps()) {
                return Optional.of(way);
            }
            for (Direction side : Direction.values()) {
                BlockPos to = cell.relative(side);
                if (asked.add(to.asLong()) && ground.walkable(to)) {
                    from.put(to.asLong(), at);
                    next.enqueue(to.asLong());
                }
            }
        }
        return Optional.empty();
    }

    private static List<BlockPos> back(Long2LongOpenHashMap from, long at) {
        List<BlockPos> way = new ArrayList<>();
        for (long cell = at; cell != NONE; cell = from.get(cell)) {
            way.add(BlockPos.of(cell));
        }
        return way;
    }
}
