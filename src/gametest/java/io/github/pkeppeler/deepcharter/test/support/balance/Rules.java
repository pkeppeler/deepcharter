package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetPrices;
import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.fuel.FuelPrices;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.pad.PadPrices;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.Optional;

/**
 * The model's place for every thing with a price (ADR 0229). It reads the game's registry and has no list of what is in
 * it: a new kind does not compile until {@link #of} handles it, and a new entry fails until it has a rule here.
 *
 * <p>A new entry:
 * <ul>
 * <li><b>a ware, a payment or a running cost</b> is counted, so {@link Dive} or {@link ProgressionModel} has to read it
 * through {@link Prices};
 * <li><b>a lasting thing</b> needs a {@link Buy}: a new part or suit tier has one by itself;
 * <li><b>a choice</b> gets a line in {@link #choice}, <b>a loss</b> one in {@link #loss}.
 * </ul>
 */
public final class Rules {
    /** What to do about an entry the model cannot place, at the end of each message. */
    static final String FIX = " Edit src/gametest/java/io/github/pkeppeler/deepcharter/test/support/balance/Rules.java"
            + " (its Javadoc says how), then run tools/gametest.sh 'economy_balance_test*'.";

    private Rules() {}

    /** The rule of {@code entry}. Throws, saying what to do, when it has none. */
    public static Rule of(EconomyEntry entry) {
        return switch (entry) {
            case Gain.Ware ware -> new Rule.Counted();
            case Gain.Payout payout -> payout(payout);
            case Cost cost ->
                switch (cost.kind()) {
                    case LASTING ->
                        Buy.of(cost).orElseThrow(() -> none(cost)).reachable()
                                ? new Rule.Counted()
                                : new Rule.OutOfReach();
                    case RUNNING -> new Rule.Counted();
                    case CHOICE -> choice(cost).orElseThrow(() -> none(cost));
                    case AFTER_LOSS -> loss(cost).orElseThrow(() -> none(cost));
                };
        };
    }

    private static IllegalStateException none(Cost cost) {
        return new IllegalStateException(cost.id() + " has a price ($" + cost.dollars() + ", " + cost.kind()
                + ") and the balance model has no rule" + " for it." + FIX);
    }

    private static Rule payout(Gain.Payout payout) {
        // The vault needs six different relics, and few crews finish the set before they leave layer 2.
        if (payout == FindSetPrices.VAULT) {
            return new Rule.Aside(2, 1);
        }
        // The ore would have sold for the same.
        WorkOrder hands = WorkOrder.FOUNDERS_HANDS;
        if (payout == hands.pay()) {
            return new Rule.Aside(1, 1, hands.quantity() * hands.ore().sale().dollars());
        }
        return new Rule.Counted();
    }

    private static Optional<Rule> choice(Cost cost) {
        for (Consumable item : Consumable.values()) {
            if (item.sale() == cost) {
                return Optional.of(item(item));
            }
        }
        for (Building building : Building.values()) {
            if (building.fuseSale() == cost) {
                return Optional.of(new Rule.Aside(
                        switch (building) {
                            case PAY_OFFICE, BRICKWORKS -> 1;
                            case PERSONNEL_OFFICE -> 2;
                            case HOIST_HOUSE -> 3;
                        },
                        1));
            }
        }
        return Optional.ofNullable(Map.<Cost, Rule>of(
                        HangarPrices.REPAINT,
                        new Rule.Aside(1, 1),
                        PadPrices.PLATE,
                        new Rule.Aside(3, 1),
                        // A Prospector with its crew aboard, to a plate on layer 3's floor: 10 of mass, 8 steps down.
                        PadPrices.TRIP,
                        new Rule.Aside(3, 80),
                        // An engine cannot take more soot than this before it limps.
                        FuelPrices.SOOT_LITRE,
                        new Rule.Aside(1, FuelTuning.DEFAULT.soot().limpLitres()),
                        // A full rack of the best coolant system.
                        FuelPrices.COOLANT_CANISTER,
                        new Rule.Aside(
                                2,
                                PodCoolantTuning.DEFAULT
                                        .tier(ComponentTrack.COOLANT.maxTier())
                                        .canisters()))
                .get(cost));
    }

    /** (A) How many of an item a pilot uses up on a dive, and the layer where it starts to matter. */
    private static Rule item(Consumable item) {
        return switch (item) {
            case RESERVE_FUEL_TANK, DYNAMITE, TETHER, TOW_CABLE -> new Rule.Aside(1, 1);
            case THROWN_FLARE, THROWN_DECOY, THROWN_CHARGE -> new Rule.Aside(1, 4);
            case HULL_NANOBOTS, PLASTIC_EXPLOSIVES, QUANTUM_TELEPORTER, BOLT_DRIVER, HAND_DRILL -> new Rule.Aside(2, 1);
            case SHAPED_CHARGE, BOLT -> new Rule.Aside(2, 2);
            case HULL_NANOBOTS_MK2, HULL_NANOBOTS_MK3, MATTER_TRANSMITTER, AIR_CANISTER, ROCK_DRILL ->
                new Rule.Aside(3, 1);
            case BLASTING_CHARGE -> new Rule.Counted();
        };
    }

    private static Optional<Rule> loss(Cost cost) {
        String id = cost.id().getPath();
        if (cost == HangarPrices.NEW_MOLE || cost == HangarPrices.TUG || cost == HangarPrices.WRITE_OFF) {
            return Optional.of(new Rule.Loss(1));
        }
        return switch (id) {
            case "restore/mole" -> Optional.of(new Rule.Loss(1));
            // A Prospector works from layer 2 on and a Badger from layer 3: the first catalyst lies at each wreck.
            case "restore/prospector_ore", "catalyst/einsteinium" -> Optional.of(new Rule.Loss(2));
            case "restore/badger_ore", "catalyst/fermium" -> Optional.of(new Rule.Loss(3));
            default -> Optional.empty();
        };
    }
}
