package io.github.pkeppeler.deepcharter.repair;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;

/** What the repair station's work costs a charter. Its items are {@link Consumable#sale}. */
public final class RepairPrices {
    static final Cost.Rate HULL_POINT =
            Economy.rate("repair/hull_point", Cost.Kind.RUNNING, "hull point", RepairTuning.DEFAULT.repairCostPerHp());

    private RepairPrices() {}

    public static long hullPoint() {
        return HULL_POINT.dollars();
    }

    /** The dollars that mending {@code points} of hull takes. */
    public static long mending(float points) {
        return HULL_POINT.priceOf(points).dollars();
    }
}
