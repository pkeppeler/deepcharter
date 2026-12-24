package io.github.pkeppeler.deepcharter.economy;

import java.util.List;

/**
 * Money a charter is to pay, from its account or on its debt. Only a {@link Cost} makes one, so an amount that is no
 * entry's cannot be charged. A screen shows the {@link #dollars()} of the price that is charged.
 */
public final class Price implements Payment {
    private final List<Part> parts;

    Price(Cost cost, double units, long dollars) {
        this.parts = List.of(new Part(cost, units, dollars));
    }

    @Override
    public List<Part> parts() {
        return parts;
    }

    @Override
    public String toString() {
        return "price of $" + dollars() + " " + parts;
    }
}
