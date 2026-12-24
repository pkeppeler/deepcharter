package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.Often;

/** What the pads cost a charter. */
public final class PadPrices {
    static final Cost.Charge PLATE =
            Economy.charge("pad/plate", Cost.Kind.CHOICE, Often.ONCE_A_CHARTER, PadTuning.DEFAULT.platePrice());

    /** {@link PadFare} counts the units of a trip. */
    static final Cost.Rate TRIP =
            Economy.rate("pad/trip", Cost.Kind.CHOICE, "unit of mass and depth step", PadTuning.DEFAULT.pricePerUnit());

    private PadPrices() {}

    public static long plate() {
        return PLATE.dollars();
    }
}
