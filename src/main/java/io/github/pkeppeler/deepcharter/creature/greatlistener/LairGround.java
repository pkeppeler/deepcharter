package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.RandomSupport;
import org.jspecify.annotations.Nullable;

/**
 * What a clearing of the Halls is as a lair (#929). More than half of a hall's floor is wells, about 72 blocks deep, so
 * hardly any clearing has ground that a person can fight on: a floor is laid over the wells, level with some of the
 * rock that is there. No rock is cut, for what lies behind it may be lava: mounds stay, and a foot may stand on one.
 */
final class LairGround {
    /** Shares of the ground's columns, in hundredths, at whose height the floor is tried, the middling ones first. */
    private static final int[] TRIED = {50, 60, 40, 70, 30, 80, 90};
    /** Fewer columns of ground than this, and the floor would hang on nothing. */
    private static final int LEAST_GROUND = 100;
    /** Rows under the Halls that still count as their floor, and that are read of a hole. */
    static final int UNDER = 8;
    /** Of the {@link #UNDER} rows of a hole, as many with walls right over those of the next, and it was dug. */
    private static final int STRAIGHT = 4;
    /** Rows over the Halls to which their roof is looked for. */
    static final int OVER = 20;

    private static final int ROCK = Integer.MAX_VALUE;
    private static final int WELL = Integer.MIN_VALUE;
    /** A column that goes on past the rows that are read. */
    private static final int NO_ROOF = Integer.MAX_VALUE;

    /**
     * The lair that a clearing makes.
     *
     * @param middle  over the middle of the floor
     * @param floor   the cells that are laid
     * @param feet    where its four feet stand, one to a quarter: the first open cell over the ground there
     * @param nervium where the Nervium stands
     */
    record Plan(BlockPos middle, List<BlockPos> floor, List<BlockPos> feet, BlockPos nervium) {
        Plan {
            floor = List.copyOf(floor);
            feet = List.copyOf(feet);
        }
    }

    /** What came of a look: the lair, or why there is none here. */
    sealed interface Look {
        record Fits(Plan plan) implements Look {}

        record No(String why) implements Look {}
    }

    private final BlockGetter blocks;
    private final GreatListenerTuning.Lair tuning;
    private final int side;
    private final int lowX;
    private final int lowZ;
    private final int[][] floor;
    private final int[][] roof;

    private LairGround(BlockGetter blocks, BlockPos middle, GreatListenerTuning.Lair tuning) {
        this.blocks = blocks;
        this.tuning = tuning;
        this.side = 2 * tuning.radius() + 1;
        this.lowX = middle.getX() - tuning.radius();
        this.lowZ = middle.getZ() - tuning.radius();
        this.floor = new int[side][side];
        this.roof = new int[side][side];
    }

    /** Looks at the clearing whose middle column is {@code middle}'s. Its chunks are loaded. */
    static Look look(BlockGetter blocks, BlockPos middle, Zones.Span halls, Predicate<BlockState> built) {
        LairGround ground = new LairGround(blocks, middle, GreatListenerTuning.DEFAULT.lair());
        List<Integer> heights = ground.read(halls);
        if (heights.size() < LEAST_GROUND) {
            return new Look.No("no ground");
        }
        heights.sort(null);
        String why = "no four feet";
        int before = WELL;
        for (int share : TRIED) {
            int row = heights.get(heights.size() * share / 100);
            if (row == before) {
                continue;
            }
            before = row;
            if (!ground.isHighEnough(row)) {
                why = "low roof";
                continue;
            }
            Plan plan = ground.plan(row);
            if (plan != null) {
                if (ground.hasShaft(row, halls)) {
                    return new Look.No("a shaft in it");
                }
                return ground.placed(row, built)
                        .<Look>map(at -> new Look.No(
                                "somebody placed " + blocks.getBlockState(at) + " at " + at.toShortString()))
                        .orElseGet(() -> new Look.Fits(plan));
            }
        }
        return new Look.No(why);
    }

    static boolean isOpen(BlockGetter blocks, BlockPos at) {
        BlockState state = blocks.getBlockState(at);
        return state.getFluidState().isEmpty()
                && state.getCollisionShape(blocks, at).isEmpty();
    }

    /** Reads each column's floor and roof from the middle of the Halls, and answers the heights of the ground. */
    private List<Integer> read(Zones.Span halls) {
        List<Integer> heights = new ArrayList<>();
        int half = (halls.low() + halls.high()) / 2;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                at.set(lowX + x, half, lowZ + z);
                if (!isOpen(blocks, at)) {
                    floor[x][z] = ROCK;
                    roof[x][z] = half;
                    continue;
                }
                while (at.getY() > halls.low() - UNDER && isOpen(blocks, at)) {
                    at.move(Direction.DOWN);
                }
                boolean well = isOpen(blocks, at);
                floor[x][z] = well ? WELL : at.getY() + 1;
                if (!well) {
                    heights.add(at.getY() + 1);
                }
                at.setY(half);
                while (at.getY() < halls.high() + OVER && isOpen(blocks, at)) {
                    at.move(Direction.UP);
                }
                roof[x][z] = isOpen(blocks, at) ? NO_ROOF : at.getY();
            }
        }
        return heights;
    }

    private boolean isHighEnough(int row) {
        int reach = tuning.feetMost();
        int low = 0;
        for (int x = tuning.radius() - reach; x <= tuning.radius() + reach; x++) {
            for (int z = tuning.radius() - reach; z <= tuning.radius() + reach; z++) {
                // Not by a difference: a column of rock has no floor at all.
                low += roof[x][z] < row + tuning.height() ? 1 : 0;
            }
        }
        return low <= tuning.lowColumns();
    }

    private boolean isUnder(int x, int z) {
        return Math.hypot(x - tuning.radius(), z - tuning.radius()) <= tuning.radius() + 0.5;
    }

    /**
     * Whether somebody has dug a shaft through the floor at {@code row}, or down to it through the Halls' roof: a pod
     * climbs through open space alone, so a floor over one would shut its way home. The world has holes in both of its
     * own, thousands of them, which get their floor: only what is dug has walls that go straight up and down.
     */
    private boolean hasShaft(int row, Zones.Span halls) {
        if (hasStraight(row - 1, Direction.DOWN)) {
            return true;
        }
        // The rock over a hall is thin in places and full of geodes: a shaft is looked for wherever some of it is.
        for (int from = row + tuning.height(); from <= halls.high() + OVER; from += STRAIGHT) {
            if (hasStraight(from, Direction.UP)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasStraight(int from, Direction on) {
        Set<BlockPos> seen = new HashSet<>();
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                BlockPos at = new BlockPos(lowX + x, from, lowZ + z);
                if (isUnder(x, z) && !seen.contains(at) && isOpen(blocks, at)) {
                    Set<BlockPos> hole = hole(at);
                    seen.addAll(hole);
                    if (isStraight(hole, on)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** The open cells side by side with {@code from} in its row, as many as tell a cave from a shaft. */
    private Set<BlockPos> hole(BlockPos from) {
        Set<BlockPos> hole = new HashSet<>(Set.of(from));
        ArrayDeque<BlockPos> next = new ArrayDeque<>(hole);
        while (!next.isEmpty() && hole.size() <= tuning.shaftCells()) {
            BlockPos at = next.remove();
            for (Direction way : Direction.Plane.HORIZONTAL) {
                BlockPos to = at.relative(way);
                if (isOpen(blocks, to) && hole.add(to)) {
                    next.add(to);
                }
            }
        }
        return hole;
    }

    private boolean isStraight(Set<BlockPos> hole, Direction on) {
        if (hole.size() > tuning.shaftCells()) {
            return false;
        }
        int straight = 0;
        for (int far = 1; far <= UNDER; far++) {
            int off = far;
            boolean open = hole.stream().allMatch(cell -> isOpen(blocks, cell.relative(on, off)));
            if (!open) {
                return false;
            }
            straight += hole.stream()
                            .flatMap(cell -> Direction.Plane.HORIZONTAL.stream().map(cell::relative))
                            .filter(cell -> !hole.contains(cell))
                            .noneMatch(cell -> isOpen(blocks, cell.relative(on, off)))
                    ? 1
                    : 0;
        }
        return straight >= STRAIGHT;
    }

    /** The lair with its floor's top at {@code row}; null when four feet find no place on one piece of ground. */
    private @Nullable Plan plan(int row) {
        int[][] ground = new int[side][side];
        List<BlockPos> laid = new ArrayList<>();
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                // Under a ledge too, which hides from above that the ground there is a well.
                BlockPos under = new BlockPos(lowX + x, row - 1, lowZ + z);
                ground[x][z] = isUnder(x, z) && floor[x][z] < row ? row : floor[x][z];
                if (isUnder(x, z) && isOpen(blocks, under)) {
                    laid.add(under);
                }
            }
        }
        int[][] piece = new int[side][side];
        int pieces = 0;
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                if (piece[x][z] == 0 && ground[x][z] != ROCK && ground[x][z] >= row) {
                    List<BlockPos> walked = walk(ground, piece, ++pieces, x, z);
                    BlockPos[] feet = feet(ground, walked, row);
                    BlockPos nervium = nearest(ground, walked, row);
                    BlockPos middle = new BlockPos(lowX + tuning.radius(), row, lowZ + tuning.radius());
                    if (nervium != null && Arrays.stream(feet).allMatch(Objects::nonNull)) {
                        return new Plan(middle, laid, List.of(feet), nervium);
                    }
                }
            }
        }
        return null;
    }

    /** Every column that a person walks to from {@code x}, {@code z}, a step of one row at a time, as x, height, z. */
    private List<BlockPos> walk(int[][] ground, int[][] piece, int number, int x, int z) {
        List<BlockPos> walked = new ArrayList<>();
        ArrayDeque<BlockPos> next = new ArrayDeque<>();
        next.add(new BlockPos(x, ground[x][z], z));
        piece[x][z] = number;
        while (!next.isEmpty()) {
            BlockPos at = next.remove();
            walked.add(at);
            for (Direction way : Direction.Plane.HORIZONTAL) {
                int toX = at.getX() + way.getStepX();
                int toZ = at.getZ() + way.getStepZ();
                if (isIn(toX, toZ)
                        && piece[toX][toZ] == 0
                        && ground[toX][toZ] != ROCK
                        && ground[toX][toZ] != WELL
                        && Math.abs(ground[toX][toZ] - at.getY()) <= 1) {
                    piece[toX][toZ] = number;
                    next.add(new BlockPos(toX, ground[toX][toZ], toZ));
                }
            }
        }
        return walked;
    }

    private boolean isIn(int x, int z) {
        return x >= 0 && z >= 0 && x < side && z < side;
    }

    /** The best place in each quarter: the nearest to the middle of where a foot may stand, on flat ground. */
    private BlockPos[] feet(int[][] ground, List<BlockPos> walked, int row) {
        BlockPos[] feet = new BlockPos[4];
        double[] off = new double[4];
        double wanted = (tuning.feetLeast() + tuning.feetMost()) / 2.0;
        for (BlockPos at : walked) {
            int dx = at.getX() - tuning.radius();
            int dz = at.getZ() - tuning.radius();
            if (Math.min(Math.abs(dx), Math.abs(dz)) < tuning.feetLeast()
                    || Math.max(Math.abs(dx), Math.abs(dz)) > tuning.feetMost()
                    || at.getY() > row + tuning.mound()
                    || !isFlat(ground, at)) {
                continue;
            }
            int quarter = (dx > 0 ? 1 : 0) + (dz > 0 ? 2 : 0);
            double away = Math.hypot(Math.abs(dx) - wanted, Math.abs(dz) - wanted) + (at.getY() - row);
            if (feet[quarter] == null || away < off[quarter]) {
                feet[quarter] = new BlockPos(lowX + at.getX(), at.getY(), lowZ + at.getZ());
                off[quarter] = away;
            }
        }
        return feet;
    }

    /** The flat place on the floor itself nearest to its middle, for the Nervium; null for none among the feet. */
    private @Nullable BlockPos nearest(int[][] ground, List<BlockPos> walked, int row) {
        BlockPos best = null;
        double least = tuning.feetLeast();
        for (BlockPos at : walked) {
            double away = Math.hypot(at.getX() - tuning.radius(), at.getZ() - tuning.radius());
            if (at.getY() == row && away < least && isFlat(ground, at)) {
                best = new BlockPos(lowX + at.getX(), row, lowZ + at.getZ());
                least = away;
            }
        }
        return best;
    }

    private boolean isFlat(int[][] ground, BlockPos at) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int x = at.getX() + dx;
                int z = at.getZ() + dz;
                if (!isIn(x, z)
                        || ground[x][z] == ROCK
                        || ground[x][z] == WELL
                        || Math.abs(ground[x][z] - at.getY()) > 1) {
                    return false;
                }
            }
        }
        return true;
    }

    /** A block that somebody placed in the lair or a little way round it: in what the floor shuts off below, too. */
    private Optional<BlockPos> placed(int row, Predicate<BlockState> built) {
        BlockPos low = new BlockPos(lowX, row - UNDER, lowZ);
        BlockPos high = new BlockPos(lowX + side - 1, row + tuning.height(), lowZ + side - 1);
        for (BlockPos at : BlockPos.betweenClosed(low, high)) {
            if (built.test(blocks.getBlockState(at))) {
                return Optional.of(at.immutable());
            }
        }
        return Optional.empty();
    }

    /** What the floor is laid of: the crystal's own pale shell, with crystal in it here and there. */
    static BlockState skin(BlockPos at) {
        // By its place, so that a floor laid twice is the same.
        return Math.floorMod(RandomSupport.mixStafford13(at.asLong()), 9L) == 0
                ? LayerBlocks.LATTICE_CRYSTAL.defaultBlockState()
                : LayerBlocks.CHALCEDONY.defaultBlockState();
    }
}
