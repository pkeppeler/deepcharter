package io.github.pkeppeler.deepcharter.economy;

import java.util.Collection;

/**
 * Money on its way into a charter's account. Only a {@link Gain} makes one, so an amount that is no entry's cannot be
 * paid. A screen shows the {@link #dollars()} of the income that is paid.
 */
public final class Income {
    private final long dollars;

    Income(long dollars) {
        this.dollars = dollars;
    }

    public long dollars() {
        return dollars;
    }

    /** All of {@code incomes} as one, such as the sale of a mixed hold. */
    public static Income sum(Collection<Income> incomes) {
        return new Income(incomes.stream().mapToLong(Income::dollars).sum());
    }

    @Override
    public String toString() {
        return "income of $" + dollars;
    }
}
