package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.economy.Often;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** What the hangar charges a charter, and what its tow job pays. */
public final class HangarPrices {
    private static final HangarTuning TUNING = HangarTuning.DEFAULT;

    static final Gain.Payout TOW_JOB = Economy.payout("tow_job", Often.ONCE_A_CHARTER, TUNING.jobBounty());
    static final Cost.Charge NEW_MOLE = loss("hangar/new_mole", TUNING.newMolePrice());
    static final Cost.Charge TUG = loss("hangar/tug", TUNING.tugPrice());
    static final Cost.Charge WRITE_OFF = loss("hangar/write_off", TUNING.writeOffCost());
    static final Cost.Charge REPAINT =
            Economy.charge("hangar/repaint", Cost.Kind.CHOICE, Often.NO_LIMIT, TUNING.repaintPrice());

    private static final Map<Chassis, Cost.Charge> RESTORES = new LinkedHashMap<>();
    private static final Map<OreType, Cost.Charge> CATALYSTS = new EnumMap<>(OreType.class);

    static {
        for (Chassis chassis : Chassis.all()) {
            HangarTuning.RestoreCost cost = TUNING.restoreCosts().get(chassis.id());
            if (cost != null) {
                String id = "restore/" + chassis.id();
                // A crew buys a bigger pod by restoring the wreck it finds; a Mole is restored only when it is lost.
                RESTORES.put(
                        chassis,
                        chassis.equals(Chassis.MOLE)
                                ? loss(id, cost.money())
                                : Economy.charge(id, Cost.Kind.LASTING, Often.ONCE_A_CHARTER, cost.money()));
                // Paid in ore and not in money, so it is worth what the ore sells for. The first lies at the wreck.
                cost.catalyst()
                        .ifPresent(ore -> loss(id + "_ore", (long) ore.ore().value() * ore.count()));
            }
        }
        TUNING.catalysts()
                .forEach(catalyst -> CATALYSTS.put(
                        catalyst.ore(),
                        loss("catalyst/" + catalyst.ore().itemId().getPath(), catalyst.shopPrice())));
    }

    private HangarPrices() {}

    private static Cost.Charge loss(String id, long dollars) {
        return Economy.charge(id, Cost.Kind.AFTER_LOSS, Often.NO_LIMIT, dollars);
    }

    /** The money that restoring a wreck of {@code chassis} costs; {@link HangarTuning#restoreCost} has its catalyst. */
    static Cost.Charge restore(Chassis chassis) {
        return Objects.requireNonNull(RESTORES.get(chassis), () -> "no restore price for chassis " + chassis.id());
    }

    /** What the repair station asks for one of a restore's catalyst. */
    static Cost.Charge catalyst(OreType ore) {
        return Objects.requireNonNull(CATALYSTS.get(ore), () -> ore + " is no catalyst");
    }

    public static long towJob() {
        return TOW_JOB.dollars();
    }

    public static long newMole() {
        return NEW_MOLE.dollars();
    }

    public static long tug() {
        return TUG.dollars();
    }

    public static long writeOff() {
        return WRITE_OFF.dollars();
    }

    public static long repaint() {
        return REPAINT.dollars();
    }

    public static long restoring(Chassis chassis) {
        return restore(chassis).dollars();
    }

    /** The dollars the repair station asks for one of a restore's catalyst. */
    public static long catalystFor(OreType ore) {
        return catalyst(ore).dollars();
    }
}
