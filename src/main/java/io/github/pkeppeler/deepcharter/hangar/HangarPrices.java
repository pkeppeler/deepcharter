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
    /** A new Mole for a player whose last one was scrapped or destroyed: what restoring it would have cost. */
    static final Cost.ByDepth NEW_MOLE = Economy.byDepth("hangar/new_mole", LossTuning.DEFAULT::restoredAt);

    static final Cost.Charge TUG = loss("hangar/tug", TUNING.tugPrice());
    static final Cost.ByDepth WRITE_OFF = Economy.byDepth("hangar/write_off", LossTuning.DEFAULT::givenUpAt);
    /** Restoring a pod that the charter had already. */
    static final Cost.ByDepth RESTORE = Economy.byDepth("hangar/restore", LossTuning.DEFAULT::restoredAt);

    static final Cost.Charge REPAINT =
            Economy.charge("hangar/repaint", Cost.Kind.CHOICE, Often.NO_LIMIT, TUNING.repaintPrice());

    private static final Map<Chassis, Cost.Charge> RESTORES = new LinkedHashMap<>();
    private static final Map<OreType, Cost.Charge> CATALYSTS = new EnumMap<>(OreType.class);

    static {
        for (Chassis chassis : Chassis.all()) {
            HangarTuning.RestoreCost cost = TUNING.restoreCosts().get(chassis.id());
            if (cost != null) {
                String id = "restore/" + chassis.id();
                // Of a wreck that a crew finds, which is how it buys a bigger pod. A Mole is issued, so one found was
                // lost.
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

    /**
     * The money that restoring a wreck of {@code chassis} costs a crew that finds it; {@link HangarTuning#restoreCost}
     * has its catalyst.
     */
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

    /** A new Mole after one lost {@code depth} metres down. */
    public static long newMole(int depth) {
        return NEW_MOLE.dollars(depth);
    }

    /** Restoring a pod the charter had, lost {@code depth} metres down. */
    public static long restoringOwn(int depth) {
        return RESTORE.dollars(depth);
    }

    public static long tug() {
        return TUG.dollars();
    }

    /** Giving up a wreck lost {@code depth} metres down. */
    public static long writeOff(int depth) {
        return WRITE_OFF.dollars(depth);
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
