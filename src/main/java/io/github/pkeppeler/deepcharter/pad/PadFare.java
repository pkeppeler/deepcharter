package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.economy.Price;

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

    /** What it costs to send {@code mass} to or from a plate {@code depth} blocks down, either way. */
    public static Price of(int depth, int mass) {
        return PadPrices.TRIP.price((long) steps(depth) * mass);
    }

    private static int steps(int depth) {
        return Math.max(1, Math.ceilDiv(depth, PadTuning.DEFAULT.depthStep()));
    }
}
