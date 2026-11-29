package io.github.pkeppeler.deepcharter.pod;

import java.util.OptionalInt;

/**
 * When the low-hull alarm sounds for a pilot and how fast it repeats (#1664): at or under the share of the hull the
 * hull gauge warns from, wherever the pod is, from every {@link #SLOW_TICKS} at that share to every {@link #FAST_TICKS}
 * at an empty hull. The client's {@code HullAlarmCue} plays it; this is the rule, so a server GameTest pins it.
 */
public final class HullAlarm {
    /** Ticks between whoops at the low share: 1.2 seconds. */
    public static final int SLOW_TICKS = 24;
    /** Ticks between whoops at an empty hull: 0.4 seconds, a little longer than one whoop. */
    public static final int FAST_TICKS = 8;

    private HullAlarm() {}

    /**
     * The ticks from one whoop to the next for a pod at {@code hull} of {@code maxHull}, or empty while the hull is
     * above {@code lowFraction} of its max or the pod has no hull to read.
     */
    public static OptionalInt intervalTicks(float hull, float maxHull, double lowFraction) {
        if (maxHull <= 0) {
            return OptionalInt.empty();
        }
        // The share in float, as CockpitReading divides it, so the alarm and the hull gauge turn on the same tick.
        double share = Math.max(0.0, hull / maxHull);
        if (share > lowFraction) {
            return OptionalInt.empty();
        }
        double depth = lowFraction <= 0 ? 0.0 : share / lowFraction;
        return OptionalInt.of((int) Math.round(FAST_TICKS + (SLOW_TICKS - FAST_TICKS) * depth));
    }
}
