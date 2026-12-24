package io.github.pkeppeler.deepcharter.economy;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;

/** Any amount in or out of a charter's account, for a test that needs a balance. In the game only an entry makes it. */
public final class TestMoney {
    private TestMoney() {}

    public static Income income(long dollars) {
        return AccountCommands.income(dollars);
    }

    public static Price price(long dollars) {
        return AccountCommands.price(dollars);
    }

    public static Optional<CharterRefusal> deposit(MinecraftServer server, CharterId charter, long dollars) {
        return Charters.deposit(server, charter, income(dollars));
    }

    public static Optional<CharterRefusal> sell(MinecraftServer server, CharterId charter, long dollars) {
        return Charters.sell(server, charter, income(dollars));
    }

    public static Optional<CharterRefusal> spend(MinecraftServer server, CharterId charter, long dollars) {
        return Charters.spend(server, charter, price(dollars));
    }

    public static Optional<CharterRefusal> spendOnDebt(MinecraftServer server, CharterId charter, long dollars) {
        return Charters.spendOnDebt(server, charter, price(dollars));
    }

    public static Optional<CharterRefusal> borrow(MinecraftServer server, CharterId charter, long dollars) {
        return Charters.borrow(server, charter, price(dollars));
    }
}
