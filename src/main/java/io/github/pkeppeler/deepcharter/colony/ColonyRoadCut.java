package io.github.pkeppeler.deepcharter.colony;

import java.util.Optional;
import java.util.function.IntBinaryOperator;

/**
 * The road cut (#1915, ADR 0153): where the ground along a {@link ColonyRoad} rises past the pad's level, the road
 * holds the level instead, as a cutting through the rise and a causeway over the dips and pits before it, until the
 * ground meets it past the graded margin and the road's last plate. A pod has no step-up, so a road that followed the
 * grade would stop it at the first rise. The road's level never rises going out, so a pod drives the whole cut
 * outbound. Coming home it drives the level part to the pad; where the level comes down with lower ground, each step
 * down is a step up for a pod heading home, and the pilot lifts over it with the rotor.
 *
 * <p>Every column here is in the road's own terms: {@code beyond} blocks past the pad's edge (1 is the first column off
 * the pad) and {@code at} across it, the colony X or Z it spans ({@link ColonyRoad#x}, {@link ColonyRoad#z}). The
 * road's own columns, {@code low} to {@code high}, take the cut's level exactly. Every column round them is graded to
 * it at the steepest slope a player climbs, one block a column, so the cutting's banks and the causeway's sides are
 * walkable, and a column the rule leaves within reach keeps its ground: the cut blends into the ring with no seam.
 * Where the level itself drops more than a block between two columns (the ground it follows falls that steeply), the
 * banks beside the drop cannot be both within a block of the higher column and of the lower one: the cut wins there, so
 * nothing is raised, and the bank steps as the road does.
 *
 * <p>The plan is a pure function of the ground it reads, so the same world builds the same cut.
 */
public final class ColonyRoadCut {
    private final ColonyRoad road;
    /** The level of each column along the road, {@code [beyond]} from 1 to {@link #length()}; index 0 is unused. */
    private final int[] level;
    /** The most a column of the road is cut or filled, which is also how far the banks reach round it. */
    private final int depth;
    /** For each {@code beyond} up to {@link #reach()}: the highest ground the cut allows on the road's line. */
    private final int[] ceiling;
    /** The same: the lowest ground it allows. */
    private final int[] floor;

    private ColonyRoadCut(ColonyRoad road, int[] level, int depth) {
        this.road = road;
        this.level = level;
        this.depth = depth;
        int length = level.length - 1;
        ceiling = new int[length + depth + 1];
        floor = new int[length + depth + 1];
        for (int beyond = 1; beyond <= length + depth; beyond++) {
            int up = Integer.MAX_VALUE;
            int down = Integer.MIN_VALUE;
            for (int along = 1; along <= length; along++) {
                int apart = Math.abs(beyond - along);
                up = Math.min(up, level[along] + apart);
                down = Math.max(down, level[along] - apart);
            }
            ceiling[beyond] = up;
            floor[beyond] = down;
        }
    }

    /**
     * The cut a road needs, or empty where it needs none.
     *
     * <p>The cut runs from the pad's edge to the column before the first one past both the graded margin ({@code
     * margin} blocks wide on the road's side) and the road's last plate ({@link ColonyRoad#length()}) where the ground
     * across the road holds the pad's level or lower for {@link ColonyTuning#roadCutMeet()} columns: there the ground
     * meets it, with room for a pod to stop. So a pod heading out drives every column the road lies on. Along the cut,
     * the road holds the pad's level where the ground ahead still rises to it, and comes down with the ground where the
     * ground stays lower all the way to the end, so a road that leaves a pad above the land falls with the grade as it
     * did before. Empty when the ground already holds the level (nothing to cut), and where the ground does not meet
     * the road within {@link ColonyTuning#roadCutLength()} columns or the cut would be deeper than {@link
     * ColonyTuning#roadCutDepth()}: the road then follows the grade, and a pilot lifts over its rises with the rotor.
     *
     * @param padGround the pad's ground
     * @param ground the ground's height at {@code beyond}, {@code at}, as graded; read only along the road while
     *               planning, from the pad out
     */
    public static Optional<ColonyRoadCut> plan(ColonyRoad road, int padGround, int margin, IntBinaryOperator ground) {
        ColonyTuning tuning = ColonyTuning.DEFAULT;
        int cap = tuning.roadCutLength();
        int meet = tuning.roadCutMeet();
        int past = Math.max(margin, road.length());
        int[] highest = new int[cap + meet + 2];
        int[] lowest = new int[cap + meet + 2];
        int length = -1;
        int held = 0;
        for (int beyond = 1; beyond <= cap + meet + 1 && length < 0; beyond++) {
            highest[beyond] = Integer.MIN_VALUE;
            lowest[beyond] = Integer.MAX_VALUE;
            for (int at = road.low(); at <= road.high(); at++) {
                int height = ground.applyAsInt(beyond, at);
                highest[beyond] = Math.max(highest[beyond], height);
                lowest[beyond] = Math.min(lowest[beyond], height);
            }
            held = beyond > past && highest[beyond] <= padGround ? held + 1 : 0;
            if (held == meet) {
                length = beyond - meet;
            }
        }
        if (length < 0 || length > cap) {
            return Optional.empty();
        }
        int[] level = new int[length + 1];
        int ahead = Integer.MIN_VALUE;
        int depth = 0;
        for (int beyond = length; beyond >= 1; beyond--) {
            ahead = Math.max(ahead, highest[beyond]);
            level[beyond] = Math.min(padGround, ahead);
            depth = Math.max(depth, Math.max(highest[beyond] - level[beyond], level[beyond] - lowest[beyond]));
        }
        if (depth == 0 || depth > tuning.roadCutDepth()) {
            return Optional.empty();
        }
        return Optional.of(new ColonyRoadCut(road, level, depth));
    }

    /** The columns along the road that hold the cut's level, from the first off the pad. */
    public int length() {
        return level.length - 1;
    }

    /** The most a column of the road is cut or filled. */
    public int depth() {
        return depth;
    }

    /** The farthest column past the pad's edge the cut may change: its banks reach {@link #depth()} past its end. */
    public int reach() {
        return length() + depth;
    }

    /** The lowest {@code at} the cut may change. */
    public int lowAt() {
        return road.low() - depth;
    }

    /** The highest {@code at} the cut may change. */
    public int highAt() {
        return road.high() + depth;
    }

    /**
     * The height the column {@code beyond}, {@code at} takes, given its ground now: the road's level on the road, and
     * round it the ground brought within a block a column of the road (cut where it stands higher, filled where it lies
     * lower, the cut winning where both reach). A column the rule leaves within reach keeps {@code ground}.
     */
    public int height(int beyond, int at, int ground) {
        if (beyond < 1 || beyond > reach() || at < lowAt() || at > highAt()) {
            return ground;
        }
        int aside = at < road.low() ? road.low() - at : Math.max(at - road.high(), 0);
        if (aside == 0 && beyond <= length()) {
            return level[beyond];
        }
        int up = ceiling[beyond] + aside;
        return Math.min(Math.max(ground, floor[beyond] - aside), up);
    }
}
