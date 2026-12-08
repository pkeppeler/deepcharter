package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.pod.PodSteeringTuning;
import io.github.pkeppeler.deepcharter.pod.PodTuning;

/**
 * A scripted drive leg as a distance (#1409): the ticks a pod takes to cover it at the stock speed, so a leg stays
 * inside the room it was staged for whatever the cruise is. A leg held for a fixed number of ticks runs twice as far
 * when the cruise doubles, and reaches a wall.
 *
 * <p>{@link #CRUISE} and {@link #SPRINT} hold for a pod with no engine part, soot or lining: those change its speed
 * through {@code PodStats.MODIFY}. A scenario whose pod has one passes that pod's speed to {@link #ticks(double,
 * double)}.
 */
public final class PodLegs {
    /** The stock cruise with W held, in blocks a tick. A pod has no ramp up: it moves at this from the first tick. */
    public static final double CRUISE = PodTuning.DEFAULT.movement().horizontalSpeed();
    /** The stock speed with sprint and W held. */
    public static final double SPRINT = CRUISE * PodSteeringTuning.DEFAULT.sprintBoost();
    /** Slack for float speeds: 0.2f is a hair over 0.2, and 6 blocks must still be 30 ticks, not 29. */
    private static final double SLACK = 1e-4;

    private PodLegs() {}

    /** Ticks to cover {@code blocks} at the cruise. */
    public static int ticks(double blocks) {
        return ticks(blocks, CRUISE);
    }

    /** Whole ticks, at least one, to cover {@code blocks} at {@code speed} blocks a tick: never past the distance. */
    public static int ticks(double blocks, double speed) {
        return Math.max(1, (int) Math.floor(blocks / speed + SLACK));
    }

    /** Whole frames of {@code ticksPerFrame} ticks, at least one, to cover {@code blocks} at the cruise. */
    public static int frames(double blocks, int ticksPerFrame) {
        return Math.max(1, ticks(blocks) / ticksPerFrame);
    }
}
