package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.pod.PodSteeringTuning;
import io.github.pkeppeler.deepcharter.pod.PodTuning;

/**
 * A scripted drive leg as a distance (#1409): the ticks a pod takes to cover it at its tuned speed, so a leg stays
 * inside the room it was staged for whatever the cruise is. A leg held for a fixed number of ticks runs twice as far
 * when the cruise doubles, and reaches a wall.
 */
public final class PodLegs {
    /** The cruise with W held, in blocks a tick. A pod has no ramp up: it moves at this from the first tick. */
    public static final double CRUISE = PodTuning.DEFAULT.movement().horizontalSpeed();
    /** The speed with sprint and W held. */
    public static final double SPRINT = CRUISE * PodSteeringTuning.DEFAULT.sprintBoost();

    private PodLegs() {}

    /** Ticks to cover {@code blocks} at the cruise. */
    public static int ticks(double blocks) {
        return ticks(blocks, CRUISE);
    }

    /** Ticks to cover {@code blocks} at {@code speed} blocks a tick. */
    public static int ticks(double blocks, double speed) {
        return (int) Math.round(blocks / speed);
    }

    /** Frames of {@code ticksPerFrame} ticks to cover {@code blocks} at the cruise, at least one. */
    public static int frames(double blocks, int ticksPerFrame) {
        return Math.max(1, ticks(blocks) / ticksPerFrame);
    }
}
