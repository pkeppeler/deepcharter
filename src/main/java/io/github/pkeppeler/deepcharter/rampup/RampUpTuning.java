package io.github.pkeppeler.deepcharter.rampup;

/**
 * Tunables of the ramp-up measurement.
 *
 * @param diveTargetTicks play time by which a new player should have made their first dive (SPEC section 4: 20 minutes)
 * @param pollTicks       ticks between two looks at who is aboard a pod; the marks it finds are this exact
 */
public record RampUpTuning(long diveTargetTicks, int pollTicks) {
    public static final RampUpTuning DEFAULT = new RampUpTuning(20 * 60 * 20, 20);

    public RampUpTuning {
        if (diveTargetTicks < 1 || pollTicks < 1) {
            throw new IllegalArgumentException("ramp-up tunables must be at least 1");
        }
    }
}
