package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.Often;
import io.github.pkeppeler.deepcharter.economy.Price;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;

/** What the Company bills for a recovery (#930). */
public final class RecoveryPrices {
    private static final Cost.Charge FEE =
            Economy.charge("recovery/fee", Cost.Kind.AFTER_LOSS, Often.NO_LIMIT, RecoveryTuning.DEFAULT.feeDollars());

    private RecoveryPrices() {}

    /** The most a visit is billed. */
    static long fee() {
        return FEE.dollars();
    }

    /**
     * Takes the fee of one visit from the account of {@code charter}, as much of it as is there, and returns what it
     * took. What the account cannot cover is not owed: it never becomes debt.
     */
    static long bill(MinecraftServer server, CharterId charter) {
        long account =
                Charters.readableFind(server, charter).map(Charter::account).orElse(0L);
        if (account < 1) {
            return 0;
        }
        Price fee = FEE.priceUpTo(account);
        Optional<CharterRefusal> refusal = Charters.spend(server, charter, fee);
        if (refusal.isPresent()) {
            throw new IllegalStateException("a recovery fee within the account was refused: " + refusal.get());
        }
        return fee.dollars();
    }
}
