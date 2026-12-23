package io.github.pkeppeler.deepcharter.pad;

/** What a trip costs in power (SPEC section 11): it grows with the depth of the outpost end and the mass sent. */
public final class PadFare {
    private PadFare() {}

    /** The mass of a person on foot. */
    public static int onFoot() {
        return PadTuning.DEFAULT.personMass();
    }

    /** The mass of an empty pod of {@code seats} seats with {@code riders} people aboard. */
    public static int pod(int seats, int riders) {
        return seats * PadTuning.DEFAULT.podMassPerSeat() + riders * PadTuning.DEFAULT.personMass();
    }

    /** The dollars it takes to send {@code mass} to or from a plate {@code depth} blocks down, either way. */
    public static long of(int depth, int mass) {
        PadTuning tuning = PadTuning.DEFAULT;
        int steps = Math.max(1, Math.ceilDiv(depth, tuning.depthStep()));
        return tuning.pricePerUnit() * steps * mass;
    }
}
