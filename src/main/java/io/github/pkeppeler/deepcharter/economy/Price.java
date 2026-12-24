package io.github.pkeppeler.deepcharter.economy;

/**
 * Money a charter is to pay, from its account or on its debt. Only a {@link Cost} makes one, so an amount that is no
 * entry's cannot be charged. A screen shows the {@link #dollars()} of the price that is charged.
 */
public final class Price {
    private final long dollars;

    Price(long dollars) {
        this.dollars = dollars;
    }

    public long dollars() {
        return dollars;
    }

    @Override
    public String toString() {
        return "price of $" + dollars;
    }
}
