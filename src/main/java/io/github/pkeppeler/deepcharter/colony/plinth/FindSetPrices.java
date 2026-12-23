package io.github.pkeppeler.deepcharter.colony.plinth;

import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.economy.Often;

/** What a find set pays a charter. */
public final class FindSetPrices {
    public static final Gain.Payout VAULT =
            Economy.payout("vault_payroll", Often.ONCE_A_CHARTER, FindSetTuning.DEFAULT.vaultPayroll());

    private FindSetPrices() {}
}
