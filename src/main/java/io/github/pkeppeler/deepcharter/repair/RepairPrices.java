package io.github.pkeppeler.deepcharter.repair;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;

/** What the repair station's work costs a charter. Its items are {@link Consumable#sale}. */
public final class RepairPrices {
    public static final Cost.Rate HULL_POINT =
            Economy.rate("repair/hull_point", Cost.Kind.RUNNING, "hull point", RepairTuning.DEFAULT.repairCostPerHp());

    private RepairPrices() {}
}
