package io.github.pkeppeler.deepcharter.fuel;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;

/** What the fuel pump and an engine's service cost a charter. */
public final class FuelPrices {
    /** At the colony; {@code OutpostRates} has what an outpost's pump asks. */
    static final Cost.Rate LITRE =
            Economy.rate("fuel/litre", Cost.Kind.RUNNING, "litre", FuelTuning.DEFAULT.pricePerLitre());

    /** Soot comes only from solid fuel, which a pilot burns by choice. */
    static final Cost.Rate SOOT_LITRE = Economy.rate(
            "fuel/soot_litre",
            Cost.Kind.CHOICE,
            "litre of soot",
            FuelTuning.DEFAULT.soot().servicePerLitre());

    static final Cost.Rate COOLANT_CANISTER = Economy.rate(
            "fuel/coolant_canister", Cost.Kind.CHOICE, "canister", PodCoolantTuning.DEFAULT.canisterPrice());

    private FuelPrices() {}

    public static long litre() {
        return LITRE.dollars();
    }

    public static long sootLitre() {
        return SOOT_LITRE.dollars();
    }

    public static long coolantCanister() {
        return COOLANT_CANISTER.dollars();
    }
}
