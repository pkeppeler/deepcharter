package io.github.pkeppeler.deepcharter.economy;

import java.util.List;

/** Money that moves a charter's account, and what it is for. */
public sealed interface Payment permits Income, Price, Refund {
    /**
     * What one entry has in a payment.
     *
     * @param units   how many of it: a part of one for a hull point or a canister not whole
     * @param dollars what they come to here: not always the entry's dollars for each, since an outpost pays a share and
     *                asks more for fuel, and part of a unit is rounded to the dollar
     */
    record Part(EconomyEntry entry, double units, long dollars) {}

    /** Everything it is made of, each entry once. */
    // test-seam: the log of what moves the economy (#2350) reads it; until then only the tests do
    List<Part> parts();

    /** What the parts come to. */
    default long dollars() {
        return parts().stream().mapToLong(Part::dollars).sum();
    }
}
