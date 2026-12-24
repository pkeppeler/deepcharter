package io.github.pkeppeler.deepcharter.charter;

import io.github.pkeppeler.deepcharter.economy.TestMoney;
import java.util.Optional;

/** Gives the tests the money rules of {@link CharterData}, which are its package's, on data of no server. */
public final class CharterBooks {
    private CharterBooks() {}

    public static Optional<CharterRefusal> deposit(CharterData data, CharterId id, long dollars) {
        return data.deposit(id, TestMoney.income(dollars));
    }

    public static Optional<CharterRefusal> spend(CharterData data, CharterId id, long dollars) {
        return data.spend(id, TestMoney.price(dollars));
    }

    public static Optional<CharterRefusal> spendOnDebt(CharterData data, CharterId id, long dollars) {
        return data.spendOnDebt(id, TestMoney.price(dollars));
    }
}
