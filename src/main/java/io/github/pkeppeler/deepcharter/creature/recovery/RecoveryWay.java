package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.layer.CheckpointPresence;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The way a Recovery unit goes (#930): cell by cell, never through a fluid, a light tower's light or a block with a
 * collision shape. A block without one, such as a sign, a rail or a plant, does not stop it. The search runs out from
 * the hull or the person, each cell once and to a bound, so one that is shut in has no way to it. Reads loaded
 * ground only.
 */
final class RecoveryWay {
    private static final long NONE = Long.MIN_VALUE;
    private static final Direction[] SIDES = Direction.values();
    /** Cells it looks at for a way round somebody. */
    private static final int ROUND_CELLS = 400;
    /** Blocks from somebody's middle to a unit's that leave one between them. */
    private static final double BESIDE = 1.45;
    /** Blocks from somebody's middle to a unit's at which it is before their eyes and not in them. */
    private static final double CLEAR = 0.75;

    /** A cell to look at, {@code steps} from the hull; where there is an order the lowest {@code rank} goes first. */
    private record Next(long cell, int steps, int rank) {}

    @FunctionalInterface
    private interface Rank {
        int of(BlockPos cell, int steps);
    }

    @FunctionalInterface
    private interface Goal {
        boolean is(BlockPos cell, int steps);
    }

    private final ServerLevel level;
    private final LoadedBlocks blocks;
    /** The layer the body is in: no way leads out of it, or over the top of the world. */
    private final Optional<LayerChain.Band> band;

    /** Each open cell that was found, and the one it was found from. */
    private final Long2LongOpenHashMap from = new Long2LongOpenHashMap();

    private final LongOpenHashSet asked = new LongOpenHashSet();

    private RecoveryWay(ServerLevel level, Entity body) {
        this.level = level;
        blocks = new LoadedBlocks(level);
        band = LayerChain.bandAt(level, body.getBlockY());
    }

    /**
     * The way from a cell where one may start to {@code body}, that cell first: the nearest that {@code start}
     * allows of those {@link RecoveryTuning.Way#minSteps} off or more. One in a pocket with less room than that has
     * none: a unit never appears in a space that is shut.
     *
     * <p>Where there is too much room to look at it all, a wide hall say, the rest of the cells go on outward, the
     * farthest first. Such a way may wind, so its length says nothing: there a start is so far off along the axes.
     */
    static Optional<List<BlockPos>> from(ServerLevel level, Entity body, Predicate<BlockPos> start) {
        RecoveryTuning.Way tuning = RecoveryTuning.DEFAULT.way();
        BoundingBox hull = BoundingBox.encapsulatingPositions(hull(body)).orElseThrow();
        RecoveryWay way = new RecoveryWay(level, body);
        Queue<Next> rings = new ArrayDeque<>();
        way.leaveHull(body, rings);
        Optional<List<BlockPos>> near = way.search(
                rings,
                tuning.mostCells(),
                (cell, steps) -> 0,
                (cell, steps) -> steps >= tuning.minSteps() && start.test(cell));
        if (near.isPresent() || rings.isEmpty()) {
            return near;
        }
        Rank outward = (cell, steps) -> -off(hull, cell);
        Queue<Next> far = byRank();
        rings.forEach(next ->
                far.add(new Next(next.cell(), next.steps(), outward.of(BlockPos.of(next.cell()), next.steps()))));
        return way.search(
                far,
                2 * tuning.mostCells(),
                outward,
                (cell, steps) -> off(hull, cell) >= tuning.minSteps() && start.test(cell));
    }

    /** The way from {@code cell} to {@code body}, {@code cell} first; empty where none is open. */
    static Optional<List<BlockPos>> between(ServerLevel level, Entity body, BlockPos cell) {
        RecoveryWay way = new RecoveryWay(level, body);
        Queue<Next> next = byRank();
        way.leaveHull(body, next);
        return way.search(
                next,
                2 * RecoveryTuning.DEFAULT.way().mostCells(),
                (at, steps) -> steps + at.distManhattan(cell),
                (at, steps) -> at.equals(cell));
    }

    /**
     * {@code home} from {@code cell}, but round {@code body} and not through it: with a block between, where there is
     * room for that within a few steps.
     */
    static List<BlockPos> roundABody(ServerLevel level, Entity body, BlockPos cell, List<BlockPos> home) {
        return round(level, body, cell, home).orElse(home);
    }

    /**
     * {@code way} to {@code body}, but to a cell beside it and round it on the way there, the one nearest to where it
     * looks that can be come to so; as it is where none can, from over somebody in a shaft of their own width say.
     */
    static List<BlockPos> toBeside(ServerLevel level, Entity body, List<BlockPos> way) {
        BlockPos feet = body.blockPosition();
        Vec3 look = body.position().add(Vec3.directionFromRotation(0, body.getYRot()));
        List<BlockPos> back = way.reversed();
        return BlockPos.betweenClosedStream(feet.offset(-1, 0, -1), feet.offset(1, 0, 1))
                .map(BlockPos::immutable)
                .filter(cell -> offAcross(body, cell) >= CLEAR && isOpen(level, cell))
                .sorted(Comparator.comparingDouble(
                        cell -> Vec3.atBottomCenterOf(cell).distanceToSqr(look)))
                .map(cell -> round(level, body, cell, back)
                        .map(home -> Stream.concat(home.reversed().stream(), Stream.of(cell))
                                .toList()))
                .flatMap(Optional::stream)
                .findFirst()
                .orElse(way);
    }

    private static Optional<List<BlockPos>> round(ServerLevel level, Entity body, BlockPos cell, List<BlockPos> home) {
        int clear = 0;
        for (int i = 0; i < home.size(); i++) {
            clear = isBeside(body, home.get(i)) ? i + 1 : clear;
        }
        Map<BlockPos, Integer> goals = new HashMap<>();
        for (int i = clear; i < home.size(); i++) {
            goals.put(home.get(i), i);
        }
        if (goals.isEmpty()) {
            return Optional.empty();
        }
        Map<BlockPos, BlockPos> cameFrom = new HashMap<>(Map.of(cell, cell));
        Queue<BlockPos> next = new ArrayDeque<>(List.of(cell));
        while (!next.isEmpty() && cameFrom.size() < ROUND_CELLS) {
            BlockPos at = next.remove();
            if (goals.containsKey(at)) {
                List<BlockPos> way = new ArrayList<>(home.subList(goals.get(at), home.size()));
                for (BlockPos back = cameFrom.getOrDefault(at, cell);
                        !back.equals(cell);
                        back = cameFrom.getOrDefault(back, cell)) {
                    way.addFirst(back);
                }
                return Optional.of(way);
            }
            for (Direction side : SIDES) {
                BlockPos to = at.relative(side);
                // It begins before them, so the first steps are nearer than it would have them.
                boolean goes = !isBeside(body, to) || offAcross(body, to) > offAcross(body, at);
                if (goes && !cameFrom.containsKey(to) && isOpen(level, to)) {
                    cameFrom.put(to, at);
                    next.add(to);
                }
            }
        }
        return Optional.empty();
    }

    /** Whether a unit in {@code cell} would be less than a block beside {@code body}, or just over or under it. */
    private static boolean isBeside(Entity body, BlockPos cell) {
        AABB box = body.getBoundingBox();
        return offAcross(body, cell) < BESIDE && cell.getY() + 1 > box.minY - 1 && cell.getY() < box.maxY + 1;
    }

    private static double offAcross(Entity body, BlockPos cell) {
        return Math.max(Math.abs(cell.getX() + 0.5 - body.getX()), Math.abs(cell.getZ() + 0.5 - body.getZ()));
    }

    /** Of equal rank the cell with more steps behind it goes first: it is on its way already. */
    private static Queue<Next> byRank() {
        return new PriorityQueue<>(
                Comparator.comparingInt(Next::rank).thenComparing(Next::steps, Comparator.reverseOrder()));
    }

    /** How many steps {@code cell} is from {@code box} with nothing between. */
    private static int off(BoundingBox box, BlockPos cell) {
        return Math.max(0, Math.max(box.minX() - cell.getX(), cell.getX() - box.maxX()))
                + Math.max(0, Math.max(box.minY() - cell.getY(), cell.getY() - box.maxY()))
                + Math.max(0, Math.max(box.minZ() - cell.getZ(), cell.getZ() - box.maxZ()));
    }

    private void leaveHull(Entity body, Queue<Next> next) {
        for (BlockPos cell : hull(body)) {
            asked.add(cell.asLong());
            next.add(new Next(cell.asLong(), 0, 0));
        }
    }

    /** Goes on from {@code next} until it is at the goal, has nowhere to go or has found {@code most} cells. */
    private Optional<List<BlockPos>> search(Queue<Next> next, int most, Rank rank, Goal goal) {
        while (!next.isEmpty() && from.size() < most) {
            Next now = next.remove();
            BlockPos cell = BlockPos.of(now.cell());
            if (now.steps() > 0 && goal.is(cell, now.steps())) {
                return Optional.of(back(now.cell()));
            }
            if (now.steps() >= RecoveryTuning.DEFAULT.way().maxSteps()) {
                continue;
            }
            for (Direction side : SIDES) {
                BlockPos to = cell.relative(side);
                if (asked.add(to.asLong()) && isInside(to) && isOpen(level, blocks, to)) {
                    from.put(to.asLong(), now.steps() == 0 ? NONE : now.cell());
                    next.add(new Next(to.asLong(), now.steps() + 1, rank.of(to, now.steps() + 1)));
                }
            }
        }
        return Optional.empty();
    }

    private boolean isInside(BlockPos cell) {
        return !level.isOutsideBuildHeight(cell)
                && LayerChain.bandAt(level, cell.getY()).equals(band);
    }

    /** The cells that {@code body}'s box fills: no way leads through the hull. */
    private static List<BlockPos> hull(Entity body) {
        AABB box = body.getBoundingBox().deflate(0.05);
        List<BlockPos> cells = new ArrayList<>();
        BlockPos.betweenClosed(box).forEach(cell -> cells.add(cell.immutable()));
        return cells;
    }

    private List<BlockPos> back(long start) {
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
                && !DrawSources.inTowerLight(level, Vec3.atCenterOf(cell))
                && !CheckpointPresence.isIn(level, cell);
    }
}
