package io.github.pkeppeler.deepcharter.pod;

import java.util.OptionalInt;

/**
 * When the low-hull alarm sounds for a pilot and how fast it repeats (#1664): at or under the share of the hull the
 * hull gauge warns from, wherever the pod is, from every {@link #SLOW_TICKS} at that share to every {@link #FAST_TICKS}
 * at an empty hull. The client's {@code HullAlarmCue} plays it through a {@link Pacer}; this is the rule, so a server
 * GameTest pins it.
 */
public final class HullAlarm {
    /** Ticks between whoops at the low share: 1.6 seconds. */
    public static final int SLOW_TICKS = 32;
    /** Ticks between whoops at an empty hull, and the least between any two: 0.6 seconds, twice one whoop. */
    public static final int FAST_TICKS = 12;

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

    /**
     * One pilot's alarm over time. The first low tick whoops at once, so the cue lands as the hull crosses the line;
     * then every interval. A hull that hovers at the line, low on one tick and not the next, still waits
     * {@link #FAST_TICKS} between whoops.
     */
    public static final class Pacer {
        private int sinceWhoop = SLOW_TICKS;
        private boolean low;

        /** Advances one tick at {@code interval} ({@link #intervalTicks}); true when a whoop plays on this tick. */
        public boolean tick(OptionalInt interval) {
            sinceWhoop = Math.min(sinceWhoop + 1, SLOW_TICKS);
            boolean wasLow = low;
            low = interval.isPresent();
            if (!low || sinceWhoop < (wasLow ? interval.getAsInt() : FAST_TICKS)) {
                return false;
            }
            sinceWhoop = 0;
            return true;
        }
    }
}
