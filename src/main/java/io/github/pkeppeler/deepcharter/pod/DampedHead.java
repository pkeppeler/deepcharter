package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;

/**
 * The damped drill head (#928): with it, the Lattice's crystal rings less far under the drill ({@code Rings}) and a
 * slab with any in it takes {@link #SLOWER} times as long. Other rock is cut as before, because a fitted part never
 * comes off (ADR 0102) and a drill slower everywhere would be a buy to regret for good.
 */
public final class DampedHead {
    /** (A) Times as long that a slab with crystal in it takes. */
    public static final float SLOWER = 1.5f;

    private DampedHead() {}

    /** Whether {@code pod} has one that works: fitted, and counting for the pod's owner. */
    public static boolean fitted(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.DAMPED_HEAD) > 0;
    }
}
