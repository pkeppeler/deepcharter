package io.github.pkeppeler.deepcharter.layer;

import java.util.List;

/**
 * How hand tools fare against the rock with depth (#1647, ADR 0131), the one record of it: the slowdown of a vanilla
 * tool through layer 1 ({@link HandDepth}) and the two drills that cut rock below it ({@link HandDrill}).
 *
 * @param doublingRows rows below layer 1's first zone over which a vanilla tool's break time on natural rock doubles
 * @param shownFrom    the slowdown from which the game says a pick is slowed: under it (the first 14 rows below the
 *     Topsoil Claims, under 1.5x) the slowdown applies and is too small to tell
 * @param refusalEchoTicks ticks between two action bar echoes of a refusal while the player keeps swinging
 * @param handDrill    the hand drill, the first tier of the ladder
 * @param rockDrill    the rock drill, the second
 */
public record HandBreakTuning(
        int doublingRows, double shownFrom, int refusalEchoTicks, DrillTier handDrill, DrillTier rockDrill) {
    /**
     * The user's numbers of 2026-12-01 (#1647). The first zone of layer 1 is untouched; 24 rows a doubling puts its
     * floor at vanilla speed, the Stone Benches' floor at 6.3x and the last row of rock above layer 1's crust, 125 rows
     * down, at 37x (an iron pick: 14 s a rock, 28 s an ore).
     */
    public static final HandBreakTuning DEFAULT = new HandBreakTuning(
            24, 1.5, 60, new DrillTier(400, List.of(30, 160)), new DrillTier(800, List.of(20, 80, 200)));

    public HandBreakTuning {
        if (doublingRows < 1) {
            throw new IllegalArgumentException("doublingRows must be at least 1, got " + doublingRows);
        }
        if (shownFrom < 1.0) {
            throw new IllegalArgumentException("shownFrom must be at least 1, got " + shownFrom);
        }
        if (refusalEchoTicks < 1) {
            throw new IllegalArgumentException("refusalEchoTicks must be at least 1, got " + refusalEchoTicks);
        }
    }
}
