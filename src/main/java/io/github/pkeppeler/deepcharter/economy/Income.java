package io.github.pkeppeler.deepcharter.economy;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Money on its way into a charter's account. Only a {@link Gain} makes one, so an amount that is no entry's cannot be
 * paid. A screen shows the {@link #dollars()} of the income that is paid.
 */
public final class Income implements Payment {
    private final List<Part> parts;

    private Income(List<Part> parts) {
        this.parts = List.copyOf(parts);
    }

    Income(Gain gain, int units, long dollars) {
        this(List.of(new Part(gain, units, dollars)));
    }

    @Override
    public List<Part> parts() {
        return parts;
    }

    /** All of {@code incomes} as one, such as the sale of a mixed hold: it keeps what each is for. */
    public static Income sum(Collection<Income> incomes) {
        Map<EconomyEntry, Part> joined = new LinkedHashMap<>();
        for (Income income : incomes) {
            for (Part part : income.parts) {
                joined.merge(
                        part.entry(),
                        part,
                        (one, more) ->
                                new Part(one.entry(), one.units() + more.units(), one.dollars() + more.dollars()));
            }
        }
        return new Income(new ArrayList<>(joined.values()));
    }

    @Override
    public String toString() {
        return "income of $" + dollars() + " " + parts;
    }
}
